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
        float r = 28 * d; // M3 bottom sheet corners, like the Compose sheets
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    /** The shared Material 3 Expressive action sheet (kit/Overlay.kt), like every menu in 12Cord. */
    public Dialog show(final OnPick pick) {
        List<com.fivecord.ui.kit.SheetItem> list = new ArrayList<>();
        for (Object[] it : items) {
            String label = (String) it[1];
            boolean danger = isDanger(label);
            if (it[0] instanceof android.graphics.drawable.Drawable) {
                list.add(new com.fivecord.ui.kit.SheetItem(label, 0, danger, null, label, (android.graphics.drawable.Drawable) it[0], false));
            } else {
                list.add(new com.fivecord.ui.kit.SheetItem(label, (Integer) it[0], danger, null, label, null, false));
            }
        }
        Dialog d = com.fivecord.ui.kit.Overlay.sheet(act, title, list, item -> {
            pick.onPick(item.getLabel());
            return kotlin.Unit.INSTANCE;
        });
        lastShown = d;
        return d;
    }

    /** Leave, delete, block, remove…: shown in the error color. */
    public static boolean isDangerLabel(String label) { return isDanger(label); }

    static boolean isDanger(String label) {
        String l = label.toLowerCase(java.util.Locale.ROOT);
        return l.startsWith("delete") || l.startsWith("leave") || l.startsWith("block") || l.startsWith("remove")
                || l.startsWith("kick") || l.startsWith("ban") || l.startsWith("report") || l.startsWith("log out")
                || l.startsWith("unfriend") || l.startsWith("close dm") || l.startsWith("hang up") || l.startsWith("end ");
    }
}
