package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.BuildConfig;
import com.fivecord.R;
import com.fivecord.util.Docs;
import com.fivecord.util.Icons;
import com.fivecord.util.Markdown;
import com.fivecord.util.Palette;

import java.util.List;

/** Settings → About: "What's new" (the bundled changelog) and the Roadmap with how much of Discord is done. */
public final class DocsActivity extends Activity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    public static final String EXTRA_WHICH = "which", CHANGELOG = "changelog", ROADMAP = "roadmap";
    private float density;

    public static void open(Context ctx, String which) {
        ctx.startActivity(new Intent(ctx, DocsActivity.class).putExtra(EXTRA_WHICH, which));
    }

    private int dp(float v) { return (int) (v * density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        boolean roadmap = ROADMAP.equals(getIntent().getStringExtra(EXTRA_WHICH));
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle(roadmap ? "Roadmap" : "What's new");
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(16), dp(24));
        sv.addView(col);
        if (roadmap) fillRoadmap(col); else fillChangelog(col);
        setContentView(sv);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private TextView text(CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    // ---- changelog ---------------------------------------------------------------------

    private void fillChangelog(LinearLayout col) {
        Markdown md = new Markdown(this, App.get(this).store);
        List<Docs.Release> rel = Docs.changelog(Docs.read(this, "CHANGELOG.md"));
        for (Docs.Release r : rel) {
            boolean mine = r.version.equals(BuildConfig.VERSION_NAME);
            TextView h = text("Version " + r.version + (mine ? "  ·  you have this" : ""), 20, Palette.get().textBright, true);
            h.setPadding(0, dp(14), 0, dp(4));
            if (mine) com.fivecord.util.Icons.left(h, R.drawable.mi_new_releases, Palette.get().accent, 22);
            col.addView(h);
            TextView body = text(md.render(r.body, null), 15, Palette.get().text, false);
            body.setTag("changelog_" + r.version);
            col.addView(body);
        }
        if (rel.isEmpty()) col.addView(text("No changelog in this build.", 15, Palette.get().textMuted, false));
    }

    /** Once after each update: what's new in this version. Call from the main screen. */
    public static android.app.Dialog showWhatsNewOnce(final Activity act) {
        App app = App.get(act);
        String seen = app.prefs.lastSeenVersion();
        app.prefs.setLastSeenVersion(BuildConfig.VERSION_NAME);
        if (seen == null || seen.equals(BuildConfig.VERSION_NAME)) return null; // first install, or nothing new
        List<Docs.Release> rel = Docs.changelog(Docs.read(act, "CHANGELOG.md"));
        if (rel.isEmpty() || !rel.get(0).version.equals(BuildConfig.VERSION_NAME)) return null;
        Markdown md = new Markdown(act, app.store);
        float d = act.getResources().getDisplayMetrics().density;
        TextView t = new TextView(act);
        t.setText(md.render(rel.get(0).body, null));
        t.setTextColor(Palette.get().text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setLineSpacing(2 * d, 1f);
        t.setPadding((int) (24 * d), (int) (8 * d), (int) (24 * d), (int) (8 * d));
        ScrollView sv = new ScrollView(act);
        sv.addView(t);
        lastWhatsNew = new AlertDialog.Builder(act).setTitle("What's new in " + BuildConfig.VERSION_NAME).setView(sv)
                .setPositiveButton("Nice", null)
                .setNeutralButton("Roadmap", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface di, int w) { open(act, ROADMAP); }
                }).show();
        return lastWhatsNew;
    }

    /** Test hook. */
    public static volatile AlertDialog lastWhatsNew;

    // ---- roadmap -----------------------------------------------------------------------

    private void fillRoadmap(LinearLayout col) {
        Docs.Roadmap r = Docs.roadmap(Docs.read(this, "ROADMAP.md"));
        int pct = r.percent();
        TextView big = text(pct + "%", 44, Palette.get().textBright, true);
        big.setTag("roadmap_percent");
        big.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(big, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sub = text("of Discord's features, leaving out what's not planned", 14, Palette.get().textMuted, false);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(sub, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(bar(pct, dp(10)), barLp(dp(10), dp(12)));
        TextView counts = text(r.count(Docs.DONE) + " done  ·  " + r.count(Docs.PARTLY) + " partly done  ·  " + r.count(Docs.PLANNED) + " to do",
                13, Palette.get().textMuted, false);
        counts.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(counts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!r.intro.isEmpty()) {
            TextView intro = text(new Markdown(this, App.get(this).store).render(r.intro, null), 14, Palette.get().text, false);
            intro.setPadding(0, dp(12), 0, 0);
            col.addView(intro);
        }
        for (Docs.Area a : r.areas) {
            int ap = a.percent();
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(0, dp(20), 0, dp(4));
            TextView name = text(a.name, 17, Palette.get().textBright, true);
            head.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (ap >= 0) head.addView(text(ap + "%", 15, Palette.get().textMuted, true));
            col.addView(head);
            if (ap >= 0) col.addView(bar(ap, dp(6)), barLp(dp(6), dp(6)));
            for (Docs.Item it : a.items) col.addView(item(it));
        }
    }

    private LinearLayout.LayoutParams barLp(int h, int margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h);
        lp.topMargin = margin;
        lp.bottomMargin = margin;
        return lp;
    }

    /** A rounded progress bar in the theme's accent. */
    private View bar(final int pct, final int h) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable track = new GradientDrawable();
        track.setColor(Palette.alpha(Palette.get().textMuted, 0x40));
        track.setCornerRadius(h / 2f);
        f.setBackground(track);
        final View fill = new View(this);
        GradientDrawable fd = new GradientDrawable();
        fd.setColor(Palette.get().accent);
        fd.setCornerRadius(h / 2f);
        fill.setBackground(fd);
        f.addView(fill, new FrameLayout.LayoutParams(0, h));
        f.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                int w = (r - l) * Math.max(0, pct) / 100;
                if (fill.getLayoutParams().width != w) {
                    fill.getLayoutParams().width = w;
                    fill.post(new Runnable() { @Override public void run() { fill.requestLayout(); } });
                }
            }
        });
        return f;
    }

    private View item(Docs.Item it) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        ImageView ic = new ImageView(this);
        int icon, color;
        String what;
        switch (it.status) {
            case Docs.DONE: icon = R.drawable.mi_check_circle; color = Palette.get().success; what = "Done"; break;
            case Docs.PARTLY: icon = R.drawable.mi_schedule; color = 0xFFF0B232; what = "Partly done"; break;
            case Docs.NOT_PLANNED: icon = R.drawable.mi_block; color = Palette.get().textMuted; what = "Not planned"; break;
            default: icon = R.drawable.mi_radio_button_unchecked; color = Palette.get().textMuted; what = "Planned";
        }
        ic.setImageDrawable(Icons.get(this, icon, color, 20));
        ic.setContentDescription(what);
        row.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView t = text(it.text, 15, it.status == Docs.DONE ? Palette.get().text : Palette.get().textMuted, false);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = dp(12);
        row.addView(t, tl);
        return row;
    }
}
