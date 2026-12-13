package com.fivecord.service;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.model.Channel;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Snowflake;

import org.json.JSONObject;

/**
 * The buttons on a message notification: Reply (typed in the notification on Android 7+,
 * or in a small popup on older phones) and Mark as read. Each is one request the user asked for.
 */
public final class NotifyActions extends BroadcastReceiver {
    public static final String ACTION_REPLY = "com.twelvecord.REPLY", ACTION_READ = "com.twelvecord.MARK_READ";
    public static final String EXTRA_CHANNEL = "channel_id", KEY_TEXT = "reply_text";

    @Override public void onReceive(Context ctx, Intent i) {
        String cid = i.getStringExtra(EXTRA_CHANNEL);
        if (cid == null) return;
        if (ACTION_READ.equals(i.getAction())) { markRead(ctx, cid); return; }
        if (ACTION_REPLY.equals(i.getAction()) && Build.VERSION.SDK_INT >= 20) {
            Bundle r = RemoteInput.getResultsFromIntent(i);
            CharSequence t = r != null ? r.getCharSequence(KEY_TEXT) : null;
            if (t != null && t.toString().trim().length() > 0) send(ctx, cid, t.toString().trim(), null);
        }
    }

    public interface Done { void done(boolean ok); }

    /** Send a reply into the channel; on success the notification goes away and the channel counts as read. */
    public static void send(final Context ctx, final String channelId, String text, final Done done) {
        final App app = App.get(ctx);
        try {
            JSONObject body = new JSONObject().put("content", text).put("nonce", Snowflake.now()).put("tts", false);
            app.api.post("/channels/" + channelId + "/messages", body, new Api.Callback() {
                @Override public void onResult(String b) {
                    app.notifier.cancel(channelId);
                    try {
                        String id = new JSONObject(b).optString("id", null);
                        Channel c = app.store.channel(channelId);
                        if (c != null && id != null) { c.lastMessageId = id; app.store.markRead(c); }
                    } catch (Exception ignored) {}
                    Toast.makeText(ctx, "Sent", Toast.LENGTH_SHORT).show();
                    if (done != null) done.done(true);
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(ctx, "Couldn't send: " + e.userMessage(), Toast.LENGTH_LONG).show();
                    if (done != null) done.done(false);
                }
            });
        } catch (Exception e) {
            if (done != null) done.done(false);
        }
    }

    static void markRead(Context ctx, String channelId) {
        App app = App.get(ctx);
        app.notifier.cancel(channelId);
        Channel c = app.store.channel(channelId);
        if (c == null || c.lastMessageId == null) return;
        app.store.markRead(c);
        try { app.api.post("/channels/" + c.id + "/messages/" + c.lastMessageId + "/ack", new JSONObject().put("token", JSONObject.NULL), null); }
        catch (Exception ignored) {}
    }
}
