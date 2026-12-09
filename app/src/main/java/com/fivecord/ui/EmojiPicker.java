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
    private boolean stickerTab, gifTab;
    private String category = "recent";
    private android.view.View catsScroll;
    /** Set to get a GIFs tab (KLIPY, through Discord like the official app); gets the GIF's link. */
    public GifListener onGif;
    public interface GifListener { void onGif(String url); }

    /** A GIF search result: the link to send and a small still to show. */
    static final class Gif { String url, preview; int w, h; }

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
        root.setBackground(BottomSheet.sheetBackground(act));
        root.setClipToOutline(true);

        if (stickers) {
            LinearLayout tabs = new LinearLayout(act);
            tabs.addView(tab("Emoji", 0), new LinearLayout.LayoutParams(0, dp(44), 1));
            if (onGif != null) tabs.addView(tab("GIFs", 2), new LinearLayout.LayoutParams(0, dp(44), 1));
            tabs.addView(tab("Stickers", 1), new LinearLayout.LayoutParams(0, dp(44), 1));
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
        catsScroll = hs;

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
                if (o instanceof Gif) return false;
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
            w.setBackgroundDrawable(new ColorDrawable(0));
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

    private TextView tab(String label, final int mode) {
        TextView t = new TextView(act);
        t.setText(label);
        t.setTag("tab_" + label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(com.fivecord.util.Palette.get().textBright);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            boolean isSticker = mode == 1, isGif = mode == 2;
            if (stickerTab == isSticker && gifTab == isGif) return;
            stickerTab = isSticker;
            gifTab = isGif;
            grid.setColumnWidth(isGif ? dp(140) : isSticker ? dp(88) : dp(48));
            catsScroll.setVisibility(isGif ? View.GONE : View.VISIBLE);
            search.setText("");
            search.setHint(isGif ? "Search KLIPY" : isSticker ? "Search stickers" : "Search emoji");
            category = isSticker ? (guildId != null ? "g" + guildId : "builtin") : "recent";
            buildCategories();
            refill();
        }});
        return t;
    }

    // ---- GIFs ------------------------------------------------------------------

    private final android.os.Handler gifHandler = new android.os.Handler();
    private String gifQuery;
    private static List<Gif> trending;

    private void fillGifs(final String q) {
        gifHandler.removeCallbacksAndMessages(null);
        if (q.isEmpty() && trending != null) { items.addAll(trending); return; }
        gifQuery = q;
        // wait until typing pauses, so a search is one request
        gifHandler.postDelayed(new Runnable() { @Override public void run() { loadGifs(q); } }, q.isEmpty() ? 0 : 600);
    }

    /** Discord moved GIF search from Tenor (shut down June 2026) to KLIPY. */
    static final String GIF_PROVIDER = "klipy";

    private void loadGifs(final String q) { loadGifs(q, true); }

    private void loadGifs(final String q, final boolean withProvider) {
        String prov = withProvider ? "provider=" + GIF_PROVIDER + "&" : "";
        String path = q.isEmpty() ? "/gifs/trending-gifs?" + prov + "locale=en-US&media_format=mp4"
                : "/gifs/search?" + prov + "locale=en-US&media_format=mp4&q=" + android.net.Uri.encode(q);
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                List<Gif> l = new ArrayList<>();
                try {
                    JSONArray a = body.trim().startsWith("[") ? new JSONArray(body) : new JSONObject(body).optJSONArray("gifs");
                    if (a != null) for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        Gif g = new Gif();
                        g.url = o.optString("url", null);
                        g.preview = o.optString("preview", null);
                        if (g.preview == null || g.preview.isEmpty()) g.preview = o.optString("gif_src", o.optString("src", null));
                        g.w = o.optInt("width", 0);
                        g.h = o.optInt("height", 0);
                        if (g.url != null && g.preview != null) l.add(g);
                    }
                } catch (Exception ignored) {}
                if (l.isEmpty() && withProvider) { loadGifs(q, false); return; } // let Discord pick its default provider
                if (q.isEmpty()) trending = l;
                if (dialog == null || !dialog.isShowing() || !gifTab || !q.equals(gifQuery)) return;
                items.clear();
                items.addAll(l);
                adapter.notifyDataSetChanged();
                emptyText.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
                emptyText.setText("No GIFs found.");
            }
            @Override public void onError(ApiException e) {
                if (withProvider && e.status == 400) { loadGifs(q, false); return; }
                if (dialog != null && dialog.isShowing() && gifTab) {
                    emptyText.setVisibility(View.VISIBLE);
                    emptyText.setText("Couldn't load GIFs: " + e.userMessage());
                }
            }
        });
    }

    // ---- categories ------------------------------------------------------------

    private void buildCategories() {
        if (data == null) return;
        cats.removeAllViews();
        if (gifTab) return;
        if (stickerTab) {
            for (Guild g : orderedGuilds()) if (!g.stickers.isEmpty()) addCat("g" + g.id, g.initials(), g.iconUrl(64));
            addCat("builtin", "", null, R.drawable.mi_star);
            return;
        }
        addCat("recent", "", null, R.drawable.mi_history);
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

    private void addCat(final String key, String label, String iconUrl) { addCat(key, label, iconUrl, 0); }

    private void addCat(final String key, String label, String iconUrl, int iconRes) {
        View v;
        if (iconRes != 0) {
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.CENTER);
            iv.setImageDrawable(com.fivecord.util.Icons.get(act, iconRes, com.fivecord.util.Palette.get().textMuted, 24));
            iv.setContentDescription(key.equals("recent") ? "Recently used" : "Discord stickers");
            v = iv;
        } else if (iconUrl != null) {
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
        if (gifTab) fillGifs(q);
        else if (stickerTab) fillStickers(q);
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
        if (none) emptyText.setText(gifTab ? "Loading GIFs…" : stickerTab && category.equals("builtin") && builtinStickers == null ? "Loading stickers…"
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
        if (o instanceof Gif) {
            onGif.onGif(((Gif) o).url);
            dialog.dismiss();
            return;
        }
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
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int p) {
            Object o = items.get(p);
            return o instanceof EmojiData.Entry ? 0 : o instanceof Gif ? 2 : 1;
        }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            Object o = items.get(pos);
            if (o instanceof Gif) {
                Gif g = (Gif) o;
                ImageView iv = v instanceof ImageView ? (ImageView) v : new ImageView(act);
                int w = dp(140), h = g.w > 0 && g.h > 0 ? Math.max(dp(60), Math.min(dp(180), w * g.h / g.w)) : dp(100);
                iv.setLayoutParams(new GridView.LayoutParams(w, h));
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setPadding(dp(2), dp(2), dp(2), dp(2));
                iv.setBackgroundColor(com.fivecord.util.Palette.get().bgDarker);
                iv.setContentDescription("GIF");
                app.images.load(iv, g.preview, w, h, false);
                return iv;
            }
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
