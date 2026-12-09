package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.fivecord.R;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 5Cord's own "⋮" menu (a rounded card in the theme's colors instead of the system popup) and
 * the hardware Menu key (Galaxy S4): one press opens or closes that menu, two quick presses open
 * Search everything. Installed on every screen by wrapping its window callback.
 */
public final class MenuKeys {
    private MenuKeys() {}

    static final int ID_MORE = 0x5C0D;
    private static final long DOUBLE_MS = 350;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static long lastPress;
    private static Runnable pending;
    /** Test hook: the menu card that's showing. */
    public static volatile Dialog lastShown;

    public static void install(Activity a) {
        Window w = a.getWindow();
        Window.Callback cb = w.getCallback();
        if (cb == null || cb instanceof Wrapper) return;
        w.setCallback(new Wrapper(a, cb));
    }

    /** The Menu key (from the screen or from the open menu card). Public for tests. */
    public static void menuKey(final Activity act) {
        long now = SystemClock.uptimeMillis();
        if (pending != null && now - lastPress < DOUBLE_MS) {
            main.removeCallbacks(pending);
            pending = null;
            lastPress = 0;
            dismiss();
            SearchAllActivity.open(act);
            return;
        }
        lastPress = now;
        pending = new Runnable() { @Override public void run() {
            pending = null;
            if (lastShown != null && lastShown.isShowing()) { dismiss(); return; }
            Window.Callback cb = act.getWindow().getCallback();
            if (cb instanceof Wrapper) ((Wrapper) cb).showMenu();
        }};
        main.postDelayed(pending, DOUBLE_MS);
    }

    private static void dismiss() {
        Dialog d = lastShown;
        if (d != null && d.isShowing()) try { d.dismiss(); } catch (Exception ignored) {}
    }

    /** 0 = never (overflow), 1 = if room, 2 = always. Asks the platform; without it: icon → if room. */
    static int wants(MenuItem item) {
        try {
            Method req = item.getClass().getMethod("requiresActionButton");
            Method want = item.getClass().getMethod("requestsActionButton");
            if ((Boolean) req.invoke(item)) return 2;
            return (Boolean) want.invoke(item) ? 1 : 0;
        } catch (Throwable t) {
            return item.getIcon() == null ? 0 : 1;
        }
    }

    static final class Wrapper implements Window.Callback {
        private final Activity act;
        private final Window.Callback d;
        private Menu menu;
        private final List<MenuItem> hidden = new ArrayList<>();

        Wrapper(Activity act, Window.Callback d) { this.act = act; this.d = d; }

        /** Moves overflow items into our card: hides them from the toolbar and adds one "⋮" icon. */
        private void take(Menu m) {
            menu = m;
            // icons that fit next to the title: about one per 48dp after ~170dp for the title
            float wdp = act.getResources().getDisplayMetrics().widthPixels / act.getResources().getDisplayMetrics().density;
            int slots = Math.max(1, (int) ((wdp - 170) / 48));
            int always = 0;
            for (int i = 0; i < m.size(); i++) {
                MenuItem it = m.getItem(i);
                if (it.getItemId() != ID_MORE && it.isVisible() && !hidden.contains(it) && wants(it) == 2) always++;
            }
            int left = slots - always - 1; // one slot is the ⋮
            for (int i = 0; i < m.size(); i++) {
                MenuItem it = m.getItem(i);
                if (it.getItemId() == ID_MORE) continue;
                if (hidden.contains(it)) { it.setVisible(false); continue; }
                if (!it.isVisible()) continue;
                int w = wants(it);
                if (w == 2) continue;
                if (w == 1 && left > 0) {
                    // "if room" icons that fit stay in the bar for sure, so the system never adds its own ⋮
                    left--;
                    it.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                    continue;
                }
                hidden.add(it);
                it.setVisible(false);
            }
            boolean any = !hidden.isEmpty();
            MenuItem more = m.findItem(ID_MORE);
            if (any && more == null) {
                more = m.add(Menu.NONE, ID_MORE, 10000, "More options");
                more.setIcon(R.drawable.mi_more_vert);
                more.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            } else if (!any && more != null) m.removeItem(ID_MORE);
        }

        void showMenu() {
            if (menu == null || hidden.isEmpty() || act.isFinishing()) return;
            final float dn = act.getResources().getDisplayMetrics().density;
            final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_Dialog_NoActionBar);
            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(0, (int) (6 * dn), 0, (int) (6 * dn));
            GradientDrawable card = new GradientDrawable();
            card.setColor(Palette.get().bgDark);
            card.setCornerRadius(12 * dn);
            col.setBackground(card);
            for (final MenuItem it : hidden) {
                if (!it.isEnabled()) continue;
                LinearLayout row = new LinearLayout(act);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding((int) (16 * dn), 0, (int) (16 * dn), 0);
                row.setBackground(Palette.drawable(R.drawable.row_bg));
                row.setTag("menu_" + it.getTitle());
                if (it.getIcon() != null) {
                    ImageView iv = new ImageView(act);
                    iv.setImageDrawable(it.getIcon().getConstantState() != null ? it.getIcon().getConstantState().newDrawable().mutate() : it.getIcon());
                    iv.setColorFilter(Palette.get().textMuted);
                    LinearLayout.LayoutParams il = new LinearLayout.LayoutParams((int) (22 * dn), (int) (22 * dn));
                    il.rightMargin = (int) (16 * dn);
                    row.addView(iv, il);
                }
                TextView t = new TextView(act);
                t.setText(it.getTitle());
                t.setTextColor(Palette.get().textBright);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                if (it.isCheckable()) {
                    ImageView ck = new ImageView(act);
                    ck.setImageDrawable(Icons.get(act, it.isChecked() ? R.drawable.mi_check_circle : R.drawable.mi_radio_button_unchecked,
                            it.isChecked() ? Palette.get().accent : Palette.get().textMuted, 20));
                    row.addView(ck);
                }
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dlg.dismiss();
                        d.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, it);
                    }
                });
                col.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * dn)));
            }
            ScrollView sv = new ScrollView(act);
            sv.addView(col);
            sv.setBackground(card);
            sv.setClipToOutline(true);
            sv.setElevation(8 * dn);
            dlg.setContentView(sv);
            dlg.setCanceledOnTouchOutside(true);
            dlg.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
                @Override public boolean onKey(android.content.DialogInterface di, int code, KeyEvent e) {
                    if (code != KeyEvent.KEYCODE_MENU) return false;
                    if (e.getAction() == KeyEvent.ACTION_UP) menuKey(act);
                    return true;
                }
            });
            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(0));
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.gravity = Gravity.TOP | Gravity.RIGHT;
                lp.x = (int) (8 * dn);
                // just under the top bar: where it really ends on screen, minus the status bar the dialog sits below
                View decor = act.getWindow().getDecorView();
                int tbId = act.getResources().getIdentifier("action_bar", "id", "android");
                View tb = tbId != 0 ? decor.findViewById(tbId) : null;
                android.graphics.Rect frame = new android.graphics.Rect();
                decor.getWindowVisibleDisplayFrame(frame);
                int bottom;
                if (tb != null && tb.getHeight() > 0) {
                    int[] at = new int[2];
                    tb.getLocationOnScreen(at);
                    bottom = at[1] + tb.getHeight() - frame.top;
                } else bottom = (int) (56 * dn);
                lp.y = bottom + (int) (4 * dn);
                lp.width = (int) (240 * dn);
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                lp.dimAmount = 0.15f;
                w.setAttributes(lp);
                w.setWindowAnimations(R.style.PopupAnim);
            }
            dlg.show();
            lastShown = dlg;
        }

        // ---- the parts we change ----------------------------------------------------------

        @Override public boolean onCreatePanelMenu(int f, Menu m) {
            boolean r = d.onCreatePanelMenu(f, m);
            if (f == Window.FEATURE_OPTIONS_PANEL && r) { hidden.clear(); take(m); }
            return r;
        }

        @Override public boolean onPreparePanel(int f, View v, Menu m) {
            boolean r = d.onPreparePanel(f, v, m);
            if (f == Window.FEATURE_OPTIONS_PANEL && r) take(m);
            return r;
        }

        @Override public boolean onMenuItemSelected(int f, MenuItem item) {
            if (item.getItemId() == ID_MORE) { showMenu(); return true; }
            return d.onMenuItemSelected(f, item);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) menuKey(act);
                return true;
            }
            return d.dispatchKeyEvent(e);
        }

        // ---- everything else: as before ---------------------------------------------------

        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return d.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return d.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return d.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return d.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return d.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return d.onCreatePanelView(f); }
        @Override public boolean onMenuOpened(int f, Menu m) { return d.onMenuOpened(f, m); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams a) { d.onWindowAttributesChanged(a); }
        @Override public void onContentChanged() { d.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean h) { d.onWindowFocusChanged(h); }
        @Override public void onAttachedToWindow() { d.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { d.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, Menu m) { d.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return d.onSearchRequested(); }
        @android.annotation.TargetApi(23)
        @Override public boolean onSearchRequested(SearchEvent e) { return d.onSearchRequested(e); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback cb) { return d.onWindowStartingActionMode(cb); }
        @android.annotation.TargetApi(23)
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback cb, int type) { return d.onWindowStartingActionMode(cb, type); }
        @Override public void onActionModeStarted(ActionMode m) { d.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { d.onActionModeFinished(m); }
    }
}
