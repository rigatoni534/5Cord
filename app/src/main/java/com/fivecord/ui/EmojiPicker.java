package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Emoji;
import com.fivecord.model.Guild;
import com.fivecord.model.Sticker;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.EmojiData;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Emoji + sticker picker shown as a bottom sheet. One category is shown at a time
 * (cheap on old phones); typing in the search box searches everything.
 */
public final class EmojiPicker {
    public interface Listener {
        void onEmoji(Emoji e);
        /** Null listener for stickers = no sticker tab (e.g. picking a reaction). */
        void onSticker(Sticker s);
    }

    private static List<Sticker> builtinStickers; // GET /sticker-packs, cached for the process
    /** Test hook: the picker most recently shown. */
    public static volatile EmojiPicker lastShown;

    private final Activity act;
    private final App app;
    private final Store store;
    private final String guildId;
    private final Listener listener;
    private final boolean stickers;
    private final float density;
    private Dialog dialog;
    private EmojiData data;
    private final List<Object> items = new ArrayList<>();  // EmojiData.Entry | Emoji | Sticker
    private final GridAdapter adapter = new GridAdapter();
    private GridView grid;
    private TextView emptyText;
    private LinearLayout cats;
    private EditText search;
    private boolean stickerTab;
    private String category = "recent";

    public EmojiPicker(Activity act, String guildId, boolean withStickers, Listener l) {
        this.act = act;
        this.app = App.get(act);
        this.store = app.store;
        this.guildId = guildId;
        this.listener = l;
        this.stickers = withStickers;
        this.density = act.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return (int) (v * density); }

    public void show() {
        dialog = new Dialog(act, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_dark));

        if (stickers) {
            LinearLayout tabs = new LinearLayout(act);
            tabs.addView(tab("Emoji", false), new LinearLayout.LayoutParams(0, dp(44), 1));
            tabs.addView(tab("Stickers", true), new LinearLayout.LayoutParams(0, dp(44), 1));
            root.addView(tabs);
        }

        search = new EditText(act);
        search.setHint("Search emoji");
        search.setSingleLine(true);
        search.setTextColor(com.fivecord.util.Palette.get().textBright);
        search.setHintTextColor(com.fivecord.util.Palette.get().textMuted);
        search.setBackground(com.fivecord.util.Palette.drawable(R.drawable.input_bg));
        search.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        slp.setMargins(dp(8), dp(6), dp(8), dp(4));
        root.addView(search, slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { refill(); }
        });

        HorizontalScrollView hs = new HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        cats = new LinearLayout(act);
        hs.addView(cats);
        root.addView(hs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        grid = new GridView(act);
        grid.setColumnWidth(dp(48));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_SPACING_UNIFORM);
        grid.setVerticalSpacing(dp(2));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { pick(items.get(pos)); }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Object o = items.get(pos);
                String n = o instanceof EmojiData.Entry ? ":" + ((EmojiData.Entry) o).name() + ":"
                        : o instanceof Emoji ? ":" + ((Emoji) o).name + ":" : ((Sticker) o).name;
                Toast.makeText(act, n, Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        emptyText = new TextView(act);
        emptyText.setTextColor(com.fivecord.util.Palette.get().textMuted);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(16), dp(24), dp(16), dp(24));
        root.addView(emptyText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(com.fivecord.util.Palette.c(R.color.bg_dark)));
            int h = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.6f);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, h);
            w.setGravity(Gravity.BOTTOM);
        }
        dialog.show();
        lastShown = this;

        emptyText.setText("Loading emoji…");
        emptyText.setVisibility(View.VISIBLE);
        new Thread(new Runnable() { @Override public void run() {
            final EmojiData d = EmojiData.get(act);
            act.runOnUiThread(new Runnable() { @Override public void run() {
                data = d;
                if (EmojiData.recents(act).isEmpty()) category = "c0";
                buildCategories();
                refill();
            }});
        }}, "emoji-load").start();
    }

    private TextView tab(String label, final boolean isSticker) {
        TextView t = new TextView(act);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(com.fivecord.util.Palette.get().textBright);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (stickerTab == isSticker) return;
            stickerTab = isSticker;
            grid.setColumnWidth(isSticker ? dp(88) : dp(48));
            search.setText("");
            search.setHint(isSticker ? "Search stickers" : "Search emoji");
            category = isSticker ? (guildId != null ? "g" + guildId : "builtin") : "recent";
            buildCategories();
            refill();
        }});
        return t;
    }

    // ---- categories ------------------------------------------------------------

    private void buildCategories() {
        if (data == null) return;
        cats.removeAllViews();
        if (stickerTab) {
            for (Guild g : orderedGuilds()) if (!g.stickers.isEmpty()) addCat("g" + g.id, g.initials(), g.iconUrl(64));
            addCat("builtin", "★", null);
            return;
        }
        addCat("recent", "🕘", null);
        for (Guild g : orderedGuilds()) if (!g.emojis.isEmpty()) addCat("g" + g.id, g.initials(), g.iconUrl(64));
        for (int i = 0; i < EmojiData.CATEGORIES.length; i++) addCat("c" + i, EmojiData.CATEGORY_ICONS[i], null);
    }

    private List<Guild> orderedGuilds() {
        List<Guild> l = new ArrayList<>();
        Guild here = store.guild(guildId);
        if (here != null) l.add(here);
        for (Guild g : store.guilds) if (g != here) l.add(g);
        return l;
    }

    private void addCat(final String key, String label, String iconUrl) {
        View v;
        if (iconUrl != null) {
            ImageView iv = new ImageView(act);
            iv.setPadding(dp(8), dp(8), dp(8), dp(8));
            app.images.load(iv, iconUrl, dp(32), dp(32), true);
            v = iv;
        } else {
            TextView t = new TextView(act);
            t.setText(label);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(com.fivecord.util.Palette.get().textBright);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, label.length() > 2 ? 12 : 20);
            v = t;
        }
        v.setBackground(com.fivecord.util.Palette.drawable(key.equals(category) ? R.drawable.guild_bg_selected : R.drawable.row_bg));
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) {
            category = key;
            search.setText("");
            buildCategories();
            refill();
        }});
        cats.addView(v, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    // ---- items -------------------------------------------------------------------

    private void refill() {
        if (data == null) return;
        items.clear();
        String q = search.getText().toString().trim().replace(":", "");
        if (stickerTab) fillStickers(q);
        else if (q.length() > 0) {
            for (Guild g : orderedGuilds()) for (Emoji e : g.emojis) if (e.name.toLowerCase().contains(q.toLowerCase())) items.add(e);
            items.addAll(data.search(q, 200));
        } else if (category.equals("recent")) {
            for (String r : EmojiData.recents(act)) {
                if (r.indexOf(':') > 0 && r.matches("\\d+:.*")) {
                    String[] f = r.split(":");
                    Emoji e = findCustom(f[0]);
                    if (e != null) items.add(e);
                } else {
                    for (EmojiData.Entry e : data.all) if (e.ch.equals(r)) { items.add(e); break; }
                }
            }
        } else if (category.startsWith("g")) {
            Guild g = store.guild(category.substring(1));
            if (g != null) items.addAll(g.emojis);
        } else {
            int c = Integer.parseInt(category.substring(1));
            for (EmojiData.Entry e : data.all) if (e.category == c) items.add(e);
        }
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
        boolean none = items.isEmpty();
        emptyText.setVisibility(none ? View.VISIBLE : View.GONE);
        if (none) emptyText.setText(stickerTab && category.equals("builtin") && builtinStickers == null ? "Loading stickers…"
                : category.equals("recent") && q.length() == 0 ? "Emoji you use show up here." : "Nothing found.");
    }

    private Emoji findCustom(String id) {
        for (Guild g : store.guilds) for (Emoji e : g.emojis) if (e.id.equals(id)) return e;
        return null;
    }

    private void fillStickers(String q) {
        String ql = q.toLowerCase();
        if (q.length() > 0) {
            for (Guild g : orderedGuilds()) for (Sticker s : g.stickers) if (s.name.toLowerCase().contains(ql)) items.add(s);
            if (builtinStickers != null) for (Sticker s : builtinStickers) if (s.name.toLowerCase().contains(ql)) items.add(s);
        } else if (category.startsWith("g")) {
            Guild g = store.guild(category.substring(1));
            if (g != null) items.addAll(g.stickers);
        } else {
            if (builtinStickers == null) loadBuiltin();
            else items.addAll(builtinStickers);
        }
    }

    private void loadBuiltin() {
        app.api.get("/sticker-packs", new Api.Callback() {
            @Override public void onResult(String body) {
                List<Sticker> l = new ArrayList<>();
                try {
                    JSONArray packs = new JSONObject(body).optJSONArray("sticker_packs");
                    if (packs != null) for (int i = 0; i < packs.length(); i++) {
                        JSONArray st = packs.getJSONObject(i).optJSONArray("stickers");
                        if (st != null) for (int j = 0; j < st.length(); j++) {
                            Sticker s = Sticker.parse(st.getJSONObject(j), null);
                            s.guildId = null;
                            l.add(s);
                        }
                    }
                } catch (Exception ignored) {}
                builtinStickers = l;
                if (dialog != null && dialog.isShowing()) refill();
            }
            @Override public void onError(ApiException e) {
                if (dialog != null && dialog.isShowing()) emptyText.setText("Couldn't load stickers: " + e.userMessage());
            }
        });
    }

    /** Test hooks. */
    public Dialog dialog() { return dialog; }
    public int itemCount() { return items.size(); }
    public void pickForTests(int i) { pick(items.get(i)); }

    private void pick(Object o) {
        if (o instanceof EmojiData.Entry) {
            EmojiData.Entry e = (EmojiData.Entry) o;
            EmojiData.addRecent(act, e.ch);
            listener.onEmoji(Emoji.unicode(e.ch));
        } else if (o instanceof Emoji) {
            Emoji e = (Emoji) o;
            if (!store.canUse(e, guildId)) {
                Toast.makeText(act, e.animated || guildId == null ? "Using this emoji here needs Nitro" : "This emoji is from another server (needs Nitro)", Toast.LENGTH_SHORT).show();
                return;
            }
            EmojiData.addRecent(act, e.id + ":" + e.name + (e.animated ? ":a" : ""));
            listener.onEmoji(e);
        } else {
            Sticker s = (Sticker) o;
            if (!store.canUse(s, guildId)) {
                Toast.makeText(act, "This sticker is from another server (needs Nitro)", Toast.LENGTH_SHORT).show();
                return;
            }
            listener.onSticker(s);
        }
        dialog.dismiss();
    }

    private final class GridAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int p) { return items.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) {
            Object o = items.get(p);
            return o instanceof EmojiData.Entry ? 0 : 1;
        }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            Object o = items.get(pos);
            boolean sticker = o instanceof Sticker;
            int cell = sticker ? dp(88) : dp(48);
            if (getItemViewType(pos) == 0) {
                TextView t = v instanceof TextView ? (TextView) v : new TextView(act);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(com.fivecord.util.Palette.get().textBright);
                if (sticker) {
                    t.setText(((Sticker) o).name);
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    t.setBackgroundColor(com.fivecord.util.Palette.get().bgDark);
                } else {
                    t.setText(((EmojiData.Entry) o).ch);
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
                    t.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
                }
                t.setLayoutParams(new GridView.LayoutParams(cell, cell));
                t.setAlpha(!sticker || store.canUse((Sticker) o, guildId) ? 1f : 0.35f);
                return t;
            }
            ImageView iv = v instanceof ImageView ? (ImageView) v : new ImageView(act);
            iv.setLayoutParams(new GridView.LayoutParams(cell, cell));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(6), dp(6), dp(6), dp(6));
            iv.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            if (sticker) {
                Sticker s = (Sticker) o;
                MessageExtras.bindSticker(act, iv, s, cell);
                iv.setAlpha(store.canUse(s, guildId) ? 1f : 0.35f);
            } else {
                Emoji e = (Emoji) o;
                app.images.loadAlpha(iv, e.url(64), dp(36), dp(36));
                iv.setAlpha(store.canUse(e, guildId) ? 1f : 0.35f);
            }
            return iv;
        }
    }
}
