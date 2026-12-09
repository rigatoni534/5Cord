package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.fivecord.R;

import java.util.ArrayList;
import java.util.List;

/** Material (2014) bottom sheet: a list of icon + label actions sliding up from the bottom. */
public final class BottomSheet {
    public interface OnPick { void onPick(String label); }

    private final Activity act;
    private final List<Object[]> items = new ArrayList<>();
    private String title;
    /** For tests: the sheet shown most recently. */
    public static volatile Dialog lastShown;

    public BottomSheet(Activity act) { this.act = act; }

    public BottomSheet title(String t) { title = t; return this; }

    public BottomSheet add(int icon, String label) { items.add(new Object[] { icon, label }); return this; }

    /** An item with a ready-made (already coloured) icon, e.g. a status dot. */
    public BottomSheet add(android.graphics.drawable.Drawable icon, String label) { items.add(new Object[] { icon, label }); return this; }

    public int size() { return items.size(); }

    /** Bottom sheets: the theme's dark surface with rounded top corners. */
    public static android.graphics.drawable.GradientDrawable sheetBackground(Activity act) {
        float d = act.getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(com.fivecord.util.Palette.c(R.color.bg_dark));
        float r = 16 * d;
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    public Dialog show(final OnPick pick) {
        float d = act.getResources().getDisplayMetrics().density;
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, (int) (6 * d), 0, (int) (8 * d));
        // drag handle at the top, like Discord's sheets
        View handle = new View(act);
        android.graphics.drawable.GradientDrawable hd = new android.graphics.drawable.GradientDrawable();
        hd.setColor(com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().textMuted, 0x80));
        hd.setCornerRadius(2 * d);
        handle.setBackground(hd);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams((int) (36 * d), (int) (4 * d));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = (int) (6 * d);
        col.addView(handle, hl);
        if (title != null) {
            TextView t = new TextView(act);
            t.setText(title);
            t.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (12 * d));
            col.addView(t);
        }
        for (Object[] it : items) {
            final String label = (String) it[1];
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            row.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
            ImageView iv = new ImageView(act);
            if (it[0] instanceof android.graphics.drawable.Drawable) {
                iv.setImageDrawable((android.graphics.drawable.Drawable) it[0]);
                iv.setScaleType(ImageView.ScaleType.CENTER);
            } else {
                int icon = (Integer) it[0];
                if (icon != 0) iv.setImageResource(icon);
                iv.setColorFilter(com.fivecord.util.Palette.c(R.color.text_muted));
            }
            row.addView(iv, new LinearLayout.LayoutParams((int) (24 * d), (int) (24 * d)));
            TextView t = new TextView(act);
            t.setText(label);
            t.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tl.leftMargin = (int) (32 * d); // text on the 72dp keyline
            row.addView(t, tl);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    pick.onPick(label);
                }
            });
            col.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * d)));
        }
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        sv.setBackground(sheetBackground(act));
        sv.setClipToOutline(true);
        dlg.setContentView(sv);
        dlg.setCanceledOnTouchOutside(true);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod); // slide up from the bottom
        }
        dlg.show();
        lastShown = dlg;
        return dlg;
    }
}
