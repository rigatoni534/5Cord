package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.fivecord.util.Palette;

/** Theme settings pieces: a miniature screen drawn in a palette, and a color picker. */
final class ThemeViews {
    private ThemeViews() {}

    /** A tiny 5Cord screen (status bar, app bar, server rail, channel list, chat, input) in palette p. */
    static final class Preview extends View {
        Palette p;
        boolean full; // the big preview also shows the channel list
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Preview(Context c, Palette p, boolean full) { super(c); this.p = p; this.full = full; }

        void set(Palette p) { this.p = p; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), u = w / 100f;
            paint.setShader(null);
            // status bar
            fill(c, p.statusBar, 0, 0, w, 5 * u);
            // app bar (+ gradient, + line)
            float barTop = 5 * u, barBot = 18 * u;
            if (p.appBar2 != 0) {
                paint.setShader(new LinearGradient(0, barTop, 0, barBot, p.appBar, p.appBar2, Shader.TileMode.CLAMP));
                c.drawRect(0, barTop, w, barBot, paint);
                paint.setShader(null);
            } else fill(c, p.appBar, 0, barTop, w, barBot);
            if (p.appBarLine != 0) fill(c, p.appBarLine, 0, barBot - 1.2f * u, w, barBot);
            pill(c, p.appBarText, 5 * u, barTop + 5 * u, 28 * u, 2.4f * u);
            pill(c, p.appBarSub, 5 * u, barTop + 8.8f * u, 18 * u, 1.6f * u);
            dot(c, p.appBarText, w - 6 * u, barTop + 6.5f * u, 1.8f * u);
            dot(c, p.appBarText, w - 12 * u, barTop + 6.5f * u, 1.8f * u);
            // body
            float x0 = 0;
            if (full) {
                fill(c, p.bgDarker, 0, barBot, 14 * u, h);
                r.set(2.5f * u, barBot + 3 * u, 11.5f * u, barBot + 12 * u);
                paint.setColor(p.accent);
                c.drawRoundRect(r, 3 * u, 3 * u, paint);
                for (int i = 0; i < 3; i++) dot(c, p.bg, 7 * u, barBot + 19 * u + i * 11 * u, 4.5f * u);
                fill(c, p.bgDark, 14 * u, barBot, 40 * u, h);
                for (int i = 0; i < 6; i++) pill(c, i == 1 ? p.textBright : p.textMuted, 17 * u, barBot + 5 * u + i * 8 * u, (i % 2 == 0 ? 18 : 14) * u, 2.2f * u);
                x0 = 40 * u;
            }
            fill(c, p.bg, x0, barBot, w, h);
            float cx = x0 + 4 * u, y = barBot + 5 * u;
            for (int i = 0; i < 3; i++) {
                dot(c, i == 1 ? p.accent : p.secondary, cx + 3.5f * u, y + 3 * u, 3.5f * u);
                pill(c, p.textBright, cx + 10 * u, y + 0.5f * u, (i == 1 ? 14 : 18) * u, 2.2f * u);
                pill(c, p.text, cx + 10 * u, y + 4.5f * u, (w - cx - 16 * u) * (i == 2 ? 0.5f : 0.8f), 2f * u);
                if (i == 1) pill(c, p.link, cx + 10 * u, y + 8 * u, 16 * u, 2f * u);
                y += 15 * u;
            }
            // input
            r.set(x0 + 3 * u, h - 11 * u, w - 3 * u, h - 3 * u);
            paint.setColor(p.bgDarker);
            c.drawRoundRect(r, 2.5f * u, 2.5f * u, paint);
            dot(c, p.accentLight, w - 8 * u, h - 7 * u, 2.2f * u);
        }

        private void fill(Canvas c, int color, float l, float t, float rgt, float b) {
            paint.setColor(color);
            c.drawRect(l, t, rgt, b, paint);
        }

        private void pill(Canvas c, int color, float x, float y, float len, float th) {
            paint.setColor(color);
            r.set(x, y, x + len, y + th);
            c.drawRoundRect(r, th / 2, th / 2, paint);
        }

        private void dot(Canvas c, int color, float x, float y, float rad) {
            paint.setColor(color);
            c.drawCircle(x, y, rad, paint);
        }
    }

    // ---- color picker -----------------------------------------------------------------------

    interface Picked { void picked(int color); }

    /** Material Design 1 500s, plus Discord blurple, Galaxy blue and some surfaces. */
    static final int[] SWATCHES = {
            0xFFF44336, 0xFFE91E63, 0xFF9C27B0, 0xFF673AB7, 0xFF3F51B5, 0xFF2196F3,
            0xFF03A9F4, 0xFF00BCD4, 0xFF009688, 0xFF4CAF50, 0xFF8BC34A, 0xFFCDDC39,
            0xFFFFEB3B, 0xFFFFC107, 0xFFFF9800, 0xFFFF5722, 0xFF795548, 0xFF607D8B,
            0xFF5865F2, 0xFF1C8DD9, 0xFF000000, 0xFF1E1F22, 0xFF313338, 0xFFFFFFFF };

    /**
     * Pick a color: swatches, a hex field and hue / saturation / brightness sliders.
     * With autoLabel, an extra button picks "automatic" (reported as 0).
     */
    static void pick(final Activity act, String title, int initial, String autoLabel, final Picked done) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int[] color = { initial != 0 ? initial : 0xFF5865F2 };
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), 0);

        LinearLayout top = new LinearLayout(act);
        top.setGravity(Gravity.CENTER_VERTICAL);
        final View preview = new View(act);
        final GradientDrawable pv = new GradientDrawable();
        pv.setCornerRadius(8 * d);
        pv.setStroke((int) d, 0x40808080);
        preview.setBackground(pv);
        top.addView(preview, new LinearLayout.LayoutParams((int) (56 * d), (int) (40 * d)));
        final EditText hex = new EditText(act);
        hex.setSingleLine(true);
        hex.setTypeface(Typeface.MONOSPACE);
        hex.setFilters(new InputFilter[] { new InputFilter.LengthFilter(7) });
        hex.setTag("hex");
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        hp.leftMargin = (int) (12 * d);
        top.addView(hex, hp);
        col.addView(top);

        // swatches, 6 per row
        final LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        final SeekBar[] hsv = new SeekBar[3];
        final boolean[] quiet = { false };
        final Runnable[] refresh = new Runnable[1];
        LinearLayout row = null;
        for (int i = 0; i < SWATCHES.length; i++) {
            if (i % 6 == 0) {
                row = new LinearLayout(act);
                grid.addView(row);
            }
            final int sc = SWATCHES[i];
            FrameLayout cell = new FrameLayout(act);
            View dotv = new View(act);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(sc);
            g.setStroke((int) d, 0x50808080);
            dotv.setBackground(g);
            FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams((int) (32 * d), (int) (32 * d), Gravity.CENTER);
            cell.addView(dotv, dp);
            cell.setTag("swatch_" + Integer.toHexString(sc));
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { color[0] = sc; refresh[0].run(); }
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, (int) (42 * d), 1));
        }
        col.addView(grid);

        String[] names = { "Hue", "Saturation", "Brightness" };
        int[] max = { 360, 100, 100 };
        for (int k = 0; k < 3; k++) {
            TextView l = new TextView(act);
            l.setText(names[k]);
            l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            l.setPadding(0, (int) (4 * d), 0, 0);
            col.addView(l);
            hsv[k] = new SeekBar(act);
            hsv[k].setMax(max[k]);
            col.addView(hsv[k]);
        }

        refresh[0] = new Runnable() { @Override public void run() {
            quiet[0] = true;
            pv.setColor(color[0]);
            String h = String.format("#%06X", color[0] & 0xFFFFFF);
            if (!h.equalsIgnoreCase(hex.getText().toString())) { hex.setText(h); hex.setSelection(hex.length()); }
            float[] f = new float[3];
            Color.colorToHSV(color[0], f);
            hsv[0].setProgress(Math.round(f[0]));
            hsv[1].setProgress(Math.round(f[1] * 100));
            hsv[2].setProgress(Math.round(f[2] * 100));
            quiet[0] = false;
        }};
        SeekBar.OnSeekBarChangeListener sl = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (quiet[0] || !user) return;
                color[0] = Color.HSVToColor(new float[] { hsv[0].getProgress(), hsv[1].getProgress() / 100f, hsv[2].getProgress() / 100f });
                quiet[0] = true;
                pv.setColor(color[0]);
                hex.setText(String.format("#%06X", color[0] & 0xFFFFFF));
                quiet[0] = false;
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        };
        for (SeekBar s : hsv) s.setOnSeekBarChangeListener(sl);
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                if (quiet[0]) return;
                String t = e.toString().trim().replace("#", "");
                if (t.length() != 6) return;
                try {
                    color[0] = 0xFF000000 | Integer.parseInt(t, 16);
                    float[] f = new float[3];
                    Color.colorToHSV(color[0], f);
                    quiet[0] = true;
                    pv.setColor(color[0]);
                    hsv[0].setProgress(Math.round(f[0]));
                    hsv[1].setProgress(Math.round(f[1] * 100));
                    hsv[2].setProgress(Math.round(f[2] * 100));
                    quiet[0] = false;
                } catch (NumberFormatException ignored) {}
            }
        });
        refresh[0].run();

        android.widget.ScrollView sv = new android.widget.ScrollView(act);
        sv.addView(col);
        AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle(title).setView(sv)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use color", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { done.picked(color[0]); }
                });
        if (autoLabel != null) b.setNeutralButton(autoLabel, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface di, int w) { done.picked(0); }
        });
        lastPicker = b.show();
    }

    /** For tests. */
    static volatile AlertDialog lastPicker;
}
