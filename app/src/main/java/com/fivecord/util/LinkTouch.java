package com.fivecord.util;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Makes URLSpans tappable inside ListView rows without stealing the row's
 * own click / long-press (LinkMovementMethod would).
 */
public final class LinkTouch implements View.OnTouchListener {
    public static final LinkTouch INSTANCE = new LinkTouch();
    private URLSpan downSpan;

    @Override public boolean onTouch(View v, MotionEvent e) {
        TextView tv = (TextView) v;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downSpan = spanAt(tv, e);
            return downSpan != null; // only claim the gesture when it starts on a link
        }
        if (downSpan == null) return false;
        if (action == MotionEvent.ACTION_UP) {
            URLSpan s = spanAt(tv, e);
            if (s == downSpan) open(v.getContext(), s.getURL());
            downSpan = null;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            downSpan = null;
        }
        return true;
    }

    private static URLSpan spanAt(TextView tv, MotionEvent e) {
        CharSequence text = tv.getText();
        if (!(text instanceof Spanned)) return null;
        Layout layout = tv.getLayout();
        if (layout == null) return null;
        int x = (int) e.getX() - tv.getTotalPaddingLeft() + tv.getScrollX();
        int y = (int) e.getY() - tv.getTotalPaddingTop() + tv.getScrollY();
        int line = layout.getLineForVertical(y);
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null;
        int off = layout.getOffsetForHorizontal(line, x);
        URLSpan[] spans = ((Spanned) text).getSpans(off, off, URLSpan.class);
        return spans.length == 0 ? null : spans[0];
    }

    private static final java.util.regex.Pattern CHANNEL_LINK = java.util.regex.Pattern.compile(
            "^https?://(?:(?:canary|ptb|www)\\.)?discord(?:app)?\\.com/channels/(@me|\\d+)/(\\d+)(?:/(\\d+))?/?$");

    /** discord.com/channels/... and invite links open inside 5Cord; everything else in a browser. */
    public static void open(Context ctx, String url) {
        if (ctx instanceof android.app.Activity && url != null && openInApp((android.app.Activity) ctx, url)) return;
        // 12Cord's in-app browser for web links (Settings → Appearance → Open links in 12Cord)
        if (url != null && (url.startsWith("https://") || url.startsWith("http://"))
                && ctx.getSharedPreferences("fivecord", Context.MODE_PRIVATE).getBoolean("in_app_browser", true)) {
            com.fivecord.web.WebPageActivity.open(ctx, url);
            return;
        }
        openExternal(ctx, url);
    }

    static boolean openInApp(android.app.Activity act, String url) {
        java.util.regex.Matcher m = CHANNEL_LINK.matcher(url);
        if (m.find()) {
            com.fivecord.App app = com.fivecord.App.get(act);
            String gid = "@me".equals(m.group(1)) ? null : m.group(1);
            com.fivecord.model.Channel c = app.store.channel(m.group(2));
            if (c == null) {
                Toast.makeText(act, "You can't see that channel (or it isn't loaded yet)", Toast.LENGTH_SHORT).show();
                return true;
            }
            Intent i = com.fivecord.ui.ChatActivity.intent(act, c.id, gid != null ? gid : c.guildId, c.title());
            if (m.group(3) != null) i.putExtra("jump_to", m.group(3));
            act.startActivity(i);
            return true;
        }
        String code = com.fivecord.ui.Actions.inviteCodeFromLink(url);
        if (code != null) { com.fivecord.ui.Actions.openInvite(act, code); return true; }
        return false;
    }

    public static void openExternal(Context ctx, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }
}
