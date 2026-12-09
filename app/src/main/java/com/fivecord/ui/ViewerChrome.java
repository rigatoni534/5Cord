package com.fivecord.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.R;
import com.fivecord.util.Icons;

/**
 * The look shared by the picture and video popups: a dimmed backdrop over the chat, a top bar
 * (close, name, actions) that hides on tap, and swipe-to-close.
 */
public final class ViewerChrome {
    private static final int DIM = 0xE6;
    final Activity act;
    final FrameLayout root, content;
    final LinearLayout bar;
    private final ColorDrawable backdrop = new ColorDrawable(0xFF000000);
    private final float density;

    ViewerChrome(final Activity act, String title) {
        this.act = act;
        density = act.getResources().getDisplayMetrics().density;
        root = new FrameLayout(act);
        backdrop.setAlpha(DIM);
        root.setBackground(backdrop);
        content = new FrameLayout(act);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        bar = new LinearLayout(act);
        bar.setTag("viewer_bar");
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0x99000000);
        ImageButton close = button(R.drawable.mi_close, "Close");
        close.setTag("viewer_close");
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { act.finish(); } });
        bar.addView(close);
        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bar, new FrameLayout.LayoutParams(-1, (int) (56 * density), Gravity.TOP));
    }

    private ImageButton button(int icon, String label) {
        ImageButton b = new ImageButton(act);
        b.setImageDrawable(Icons.get(act, icon, 0xFFFFFFFF, 24));
        b.setContentDescription(label);
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        b.setLayoutParams(new LinearLayout.LayoutParams((int) (52 * density), (int) (56 * density)));
        return b;
    }

    /** An icon in the bar (save, share, open…); long-press shows its name. */
    ImageButton action(int icon, final String label, View.OnClickListener l) {
        ImageButton b = button(icon, label);
        b.setTag("viewer_" + label);
        b.setOnClickListener(l);
        b.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                android.widget.Toast.makeText(act, label, android.widget.Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        bar.addView(b);
        return b;
    }

    void toggleBar() {
        boolean show = bar.getVisibility() != View.VISIBLE;
        bar.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Dragging the picture fades the backdrop; far enough (or a fling) closes the popup. */
    ZoomImageView.Host dragHost(final View moving) {
        return new ZoomImageView.Host() {
            @Override public void onTap() { toggleBar(); }
            @Override public void onDrag(float dy) {
                moving.setTranslationY(dy);
                float f = Math.min(1f, Math.abs(dy) / (300 * density));
                backdrop.setAlpha((int) (DIM * (1 - 0.7f * f)));
                bar.setAlpha(1 - f);
            }
            @Override public void onDragEnd(float dy, boolean fling) {
                if (fling || Math.abs(dy) > 120 * density) {
                    moving.animate().translationY(dy > 0 ? root.getHeight() : -root.getHeight()).setDuration(150).start();
                    act.finish();
                    return;
                }
                moving.animate().translationY(0).setDuration(150).start();
                ValueAnimator va = ValueAnimator.ofInt(backdrop.getAlpha(), DIM);
                va.setDuration(150);
                va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) { backdrop.setAlpha((Integer) a.getAnimatedValue()); }
                });
                va.start();
                bar.animate().alpha(1).setDuration(150).start();
            }
        };
    }
}
