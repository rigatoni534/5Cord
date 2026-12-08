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

    public static void open(Context ctx, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }
}
