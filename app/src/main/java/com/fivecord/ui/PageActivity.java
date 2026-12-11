package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Guild;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

/**
 * A scrolling page of rows built in code (the style of Settings), shared by the server pages:
 * notification settings, server info, events, onboarding, the channel browser, discovery and the
 * admin screens. Subclasses build one "page" (an intent extra) into {@link #col}.
 */
public abstract class PageActivity extends Activity {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    static final String EXTRA_PAGE = "page", EXTRA_GUILD = "guild", EXTRA_ID = "id";

    protected App app;
    protected Store store;
    protected LinearLayout col;
    protected ScrollView scroll;
    protected float density;
    protected String page, guildId, itemId;
    protected Guild guild;

    interface Toggle { void set(boolean on); }
    interface Choice { void set(int index); }
    interface Text { void got(String s); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        page = getIntent().getStringExtra(EXTRA_PAGE);
        guildId = getIntent().getStringExtra(EXTRA_GUILD);
        itemId = getIntent().getStringExtra(EXTRA_ID);
        guild = guildId != null ? store.guild(guildId) : null;
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Palette.c(R.color.bg));
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(24));
        scroll.addView(col);
        setContentView(scroll);
        build();
    }

    /** Fill {@link #col} for {@link #page}. */
    protected abstract void build();

    /** Throw the page away and build it again (after a change). */
    protected void rebuild() {
        int y = scroll.getScrollY();
        col.removeAllViews();
        build();
        scroll.scrollTo(0, y);
    }

    protected void title(String t) { if (getActionBar() != null) getActionBar().setTitle(t); }
    protected void subtitle(String t) { if (getActionBar() != null) getActionBar().setSubtitle(t); }

    // ---- rows -------------------------------------------------------------------------------

    protected int dp(float v) { return (int) (v * density); }

    protected TextView header(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Palette.c(R.color.accent_light));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(dp(16), dp(20), dp(16), dp(6));
        col.addView(t);
        return t;
    }

    protected TextView note(CharSequence text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Palette.c(R.color.text_muted));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(dp(16), dp(12), dp(16), dp(8));
        col.addView(t);
        return t;
    }

    /** Grey "Loading…" line; the caller removes it (or the whole page is rebuilt). */
    protected TextView loading() {
        TextView t = note("Loading…");
        t.setTag("loading");
        return t;
    }

    /** A row with an icon, a title and an optional grey summary. */
    protected LinearLayout row(int icon, CharSequence title, CharSequence summary) {
        return row(icon, 0, title, summary);
    }

    protected LinearLayout row(int icon, int iconColor, CharSequence title, CharSequence summary) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        r.setBackground(Palette.drawable(R.drawable.row_bg));
        if (icon != 0) {
            ImageView iv = new ImageView(this);
            iv.setTag("icon");
            iv.setImageDrawable(Icons.get(this, icon, iconColor != 0 ? iconColor : Palette.c(R.color.text_muted), 24));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(20);
            r.addView(iv, ip);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setTag("title");
        t.setText(title);
        t.setTextColor(Palette.c(R.color.text_bright));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        texts.addView(t);
        TextView s = new TextView(this);
        s.setTag("summary");
        s.setTextColor(Palette.c(R.color.text_muted));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        if (summary != null && summary.length() > 0) s.setText(summary); else s.setVisibility(View.GONE);
        texts.addView(s);
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        col.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    protected LinearLayout button(int icon, CharSequence title, CharSequence summary, View.OnClickListener l) {
        LinearLayout r = row(icon, title, summary);
        r.setOnClickListener(l);
        return r;
    }

    /** A row that opens another page (chevron on the right). */
    protected LinearLayout link(int icon, CharSequence title, CharSequence summary, final Intent target) {
        LinearLayout r = row(icon, title, summary);
        ImageView chev = new ImageView(this);
        chev.setImageDrawable(Icons.get(this, R.drawable.mi_chevron_right, Palette.c(R.color.text_muted), 24));
        r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startActivity(target); } });
        return r;
    }

    protected Switch toggle(CharSequence title, CharSequence summary, boolean on, final Toggle t) {
        LinearLayout r = row(0, title, summary);
        final Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setTag("switch:" + title);
        SettingsActivity.tintSwitch(sw);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(12);
        r.addView(sw, lp);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton c, boolean v) { t.set(v); }
        });
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sw.toggle(); } });
        return sw;
    }

    /** Radio rows: one per option, a check on the chosen one. */
    protected void radios(final String tagPrefix, final String[] options, final String[] summaries, int cur, final Choice c) {
        final LinearLayout[] rows = new LinearLayout[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            rows[i] = row(i == cur ? R.drawable.mi_check_circle : R.drawable.mi_radio_button_unchecked,
                    i == cur ? Palette.get().accent : 0, options[i], summaries != null ? summaries[i] : null);
            rows[i].setTag(tagPrefix + i);
            rows[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    for (int j = 0; j < rows.length; j++) {
                        ((ImageView) rows[j].findViewWithTag("icon")).setImageDrawable(Icons.get(PageActivity.this,
                                j == idx ? R.drawable.mi_check_circle : R.drawable.mi_radio_button_unchecked,
                                j == idx ? Palette.get().accent : Palette.c(R.color.text_muted), 24));
                    }
                    c.set(idx);
                }
            });
        }
    }

    /** A row that shows the current choice and opens a single-choice dialog. */
    protected LinearLayout choice(final String title, final String[] options, int cur, final Choice c) {
        final int[] sel = { cur };
        final LinearLayout r = row(0, title, options[Math.max(0, Math.min(options.length - 1, cur))]);
        r.setTag("choice:" + title);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PageActivity.track(new AlertDialog.Builder(PageActivity.this).setTitle(title)
                        .setSingleChoiceItems(options, sel[0], new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                d.dismiss();
                                if (which == sel[0]) return;
                                sel[0] = which;
                                ((TextView) r.findViewWithTag("summary")).setText(options[which]);
                                c.set(which);
                            }
                        }).show());
            }
        });
        return r;
    }

    /** A text prompt (one line, or several when multiLine). */
    protected void prompt(String title, String message, String current, String hint, boolean multiLine, final Text t) {
        final EditText e = new EditText(this);
        e.setText(current);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (multiLine ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (current != null) e.setSelection(current.length());
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        PageActivity.track(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { t.got(e.getText().toString().trim()); }
                }).show());
    }

    /** "Are you sure?" with a red action. */
    protected void confirm(String title, String message, String action, final Runnable go) {
        PageActivity.track(new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(action, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { go.run(); }
                }).show());
    }

    /** The last dialog a page showed (for tests). */
    public static volatile AlertDialog lastDialog;

    static AlertDialog track(AlertDialog d) { lastDialog = d; return d; }

    // ---- API helpers --------------------------------------------------------------------------

    protected void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /** A callback that toasts errors and runs ok with the body. */
    protected Api.Callback cb(final String done, final Got ok) {
        return new Api.Callback() {
            @Override public void onResult(String body) {
                if (isFinishing()) return;
                if (done != null) toast(done);
                if (ok != null) ok.got(body);
            }
            @Override public void onError(ApiException e) {
                if (isFinishing()) return;
                Toast.makeText(PageActivity.this, Moderation.message(e), Toast.LENGTH_LONG).show();
                View l = col.findViewWithTag("loading");
                if (l instanceof TextView) ((TextView) l).setText("Couldn't load this: " + Moderation.message(e));
            }
        };
    }

    interface Got { void got(String body); }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    static Intent intent(Context c, Class<?> cls, String page, String guildId, String id) {
        return new Intent(c, cls).putExtra(EXTRA_PAGE, page).putExtra(EXTRA_GUILD, guildId).putExtra(EXTRA_ID, id);
    }
}
