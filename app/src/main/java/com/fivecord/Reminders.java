package com.fivecord;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Markdown;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Discord's message reminders ("Remind me"). The reminder is saved on Discord
 * (PUT /users/@me/saved-messages/{channel}/{message} with due_at), so it shows on your other
 * devices too, and 5Cord also sets an alarm on the phone so the notification comes on time even
 * when the app isn't open. Reminders made elsewhere arrive through the gateway and get an alarm too.
 */
public final class Reminders {
    private static final String PREFS = "reminders";

    /** A reminder this phone knows about. */
    public static final class Item {
        public String channelId, messageId, guildId, title, text;
        public long due;
    }

    private Reminders() {}

    // ---- the choices in the "Remind me" menu --------------------------------------------

    public static final String[] CHOICES = {"In 30 minutes", "In 1 hour", "In 3 hours", "Tomorrow", "Next week"};

    /** When a choice is due, from {@code now}. Tomorrow and next week are at 9 AM, like Discord. */
    public static long dueFor(String choice, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        switch (choice) {
            case "In 30 minutes": return now + 30 * 60_000L;
            case "In 1 hour": return now + 60 * 60_000L;
            case "In 3 hours": return now + 3 * 60 * 60_000L;
            case "Tomorrow": c.add(Calendar.DAY_OF_YEAR, 1); break;
            default: {
                // next Monday
                int dow = c.get(Calendar.DAY_OF_WEEK);
                int add = (Calendar.MONDAY - dow + 7) % 7;
                c.add(Calendar.DAY_OF_YEAR, add == 0 ? 7 : add);
            }
        }
        c.set(Calendar.HOUR_OF_DAY, 9);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static String iso(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'+00:00'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }

    // ---- Discord ------------------------------------------------------------------------

    /** Saves the reminder on Discord, then schedules the alarm here. */
    public static void set(final Context ctx, final Message m, final String guildId, final String title, final long due, final Api.Callback cb) {
        final App app = App.get(ctx);
        JSONObject body = new JSONObject();
        try { body.put("due_at", iso(due)); } catch (Exception ignored) {}
        app.api.put("/users/@me/saved-messages/" + m.channelId + "/" + m.id, body, new Api.Callback() {
            @Override public void onResult(String r) {
                Item it = new Item();
                it.channelId = m.channelId;
                it.messageId = m.id;
                it.guildId = guildId;
                it.title = title;
                String who = m.author != null ? app.store.displayName(guildId, m.author, m.nick) : null;
                String text = Markdown.plain(m.content);
                if (text.length() == 0 && !m.attachments.isEmpty()) text = "[attachment]";
                it.text = who != null ? who + ": " + text : text;
                it.due = due;
                schedule(ctx, it);
                if (cb != null) cb.onResult(r);
            }
            @Override public void onError(ApiException e) { if (cb != null) cb.onError(e); }
        });
    }

    /** Removes it from Discord ("Mark done") and cancels the alarm. */
    public static void remove(final Context ctx, final String channelId, final String messageId, final Api.Callback cb) {
        App.get(ctx).api.delete("/users/@me/saved-messages/" + channelId + "/" + messageId, new Api.Callback() {
            @Override public void onResult(String r) {
                cancel(ctx, messageId);
                if (cb != null) cb.onResult(r);
            }
            @Override public void onError(ApiException e) { if (cb != null) cb.onError(e); }
        });
    }

    /** A saved message from the API or the gateway (SAVED_MESSAGE_CREATE). */
    public static void fromSaved(Context ctx, JSONObject o) {
        JSONObject sd = o.optJSONObject("save_data");
        if (sd == null) sd = o;
        String due = sd.optString("due_at", null);
        if (due == null || "null".equals(due)) return;
        Item it = new Item();
        it.channelId = sd.optString("channel_id");
        it.messageId = sd.optString("message_id");
        it.guildId = sd.isNull("guild_id") ? null : sd.optString("guild_id", null);
        it.due = com.fivecord.util.TimeFmt.parseIso(due);
        JSONObject mo = o.optJSONObject("message");
        if (mo != null) {
            Message m = Message.parse(mo);
            String text = Markdown.plain(m.content);
            it.text = (m.author != null ? m.author.displayName() + ": " : "") + text;
        } else it.text = sd.optString("message_summary", "");
        com.fivecord.model.Channel c = App.get(ctx).store.channel(it.channelId);
        it.title = c != null ? (c.isPrivate() ? c.title() : "#" + c.name) : null;
        if (it.due > 0) schedule(ctx, it);
    }

    // ---- alarms on this phone -----------------------------------------------------------

    public static void schedule(Context ctx, Item it) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject o = new JSONObject();
        try {
            o.put("c", it.channelId).put("m", it.messageId).put("g", it.guildId)
             .put("t", it.title).put("x", it.text).put("d", it.due);
        } catch (Exception ignored) {}
        p.edit().putString(it.messageId, o.toString()).apply();
        alarm(ctx, it);
    }

    public static void cancel(Context ctx, String messageId) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(messageId).apply();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pending(ctx, messageId));
    }

    public static List<Item> list(Context ctx) {
        List<Item> out = new ArrayList<>();
        for (Object v : ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll().values()) {
            Item it = parse(String.valueOf(v));
            if (it != null) out.add(it);
        }
        return out;
    }

    public static Item get(Context ctx, String messageId) {
        return parse(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(messageId, null));
    }

    private static Item parse(String s) {
        if (s == null) return null;
        try {
            JSONObject o = new JSONObject(s);
            Item it = new Item();
            it.channelId = o.optString("c");
            it.messageId = o.optString("m");
            it.guildId = o.isNull("g") ? null : o.optString("g", null);
            it.title = o.isNull("t") ? null : o.optString("t", null);
            it.text = o.optString("x", "");
            it.due = o.optLong("d");
            return it;
        } catch (Exception e) { return null; }
    }

    /** After the app starts (alarms don't survive a reboot). */
    public static void rescheduleAll(Context ctx) {
        for (Item it : list(ctx)) alarm(ctx, it);
    }

    private static PendingIntent pending(Context ctx, String messageId) {
        Intent i = new Intent(ctx, Receiver.class).setAction("com.fivecord.REMIND").putExtra("m", messageId);
        int code = (int) (Long.parseLong(messageId.length() > 18 ? messageId.substring(messageId.length() - 18) : messageId) & 0x7FFFFFFF);
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void alarm(Context ctx, Item it) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        long at = Math.max(it.due, System.currentTimeMillis() + 1000);
        PendingIntent pi = pending(ctx, it.messageId);
        if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        else am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
    }

    /** Fires when a reminder is due: one notification, then it's forgotten here (Discord keeps it until you mark it done). */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context ctx, Intent intent) {
            String mid = intent.getStringExtra("m");
            Item it = get(ctx, mid);
            if (it == null) return;
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(mid).apply();
            new com.fivecord.service.Notifier(ctx).reminder(it);
        }
    }

    /** Forgets alarms for reminders that are gone from Discord. */
    public static void keepOnly(Context ctx, java.util.Set<String> messageIds) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        for (Iterator<String> i = new ArrayList<>(p.getAll().keySet()).iterator(); i.hasNext(); ) {
            String k = i.next();
            if (!messageIds.contains(k)) cancel(ctx, k);
        }
    }
}
