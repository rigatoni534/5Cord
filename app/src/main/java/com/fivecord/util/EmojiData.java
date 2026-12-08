package com.fivecord.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Built-in emoji list (assets/emoji.tsv, from GitHub's gemoji) with Discord-style
 * :aliases:. Emoji the phone's font can't draw (newer than Android 5's font) are
 * left out of the picker so it never shows empty boxes. Load off the main thread.
 */
public final class EmojiData {
    public static final String[] CATEGORIES = {"Smileys", "People", "Nature", "Food", "Travel", "Activities", "Objects", "Symbols", "Flags"};
    public static final String[] CATEGORY_ICONS = {"😀", "👋", "🐶", "🍎", "🚗", "⚽", "💡", "❤", "🏁"};

    public static final class Entry {
        public final String ch;
        public final String[] names;
        public final int category;
        Entry(String ch, String[] names, int category) { this.ch = ch; this.names = names; this.category = category; }
        public String name() { return names[0]; }
    }

    private static volatile EmojiData instance;

    public final List<Entry> all = new ArrayList<>();          // drawable ones, picker order
    private final Map<String, String> byName = new HashMap<>(); // every alias, drawable or not
    private final Map<String, String> nameOf = new HashMap<>();

    public static EmojiData get(Context ctx) {
        EmojiData d = instance;
        if (d == null) {
            synchronized (EmojiData.class) {
                if (instance == null) instance = load(ctx.getApplicationContext());
                d = instance;
            }
        }
        return d;
    }

    /** Already loaded (no disk access), or null. */
    public static EmojiData peek() { return instance; }

    private static EmojiData load(Context ctx) {
        EmojiData d = new EmojiData();
        List<String[]> rows = new ArrayList<>();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(ctx.getAssets().open("emoji.tsv"), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split("\t");
                if (f.length == 4) rows.add(f);
            }
            r.close();
        } catch (Exception ignored) {}
        Set<String> unsupported = unsupported(ctx, rows);
        for (String[] f : rows) {
            String[] names = f[3].split(",");
            for (String n : names) if (!d.byName.containsKey(n)) d.byName.put(n, f[2]);
            d.nameOf.put(f[2], names[0]);
            if (!unsupported.contains(f[2])) d.all.add(new Entry(f[2], names, Integer.parseInt(f[0])));
        }
        return d;
    }

    /** Unicode character for an alias like "thumbsup", or null. */
    public String unicode(String alias) { return byName.get(alias); }

    /** Main alias for a character, e.g. "😀" -> "grinning". */
    public String name(String ch) {
        String n = nameOf.get(ch);
        if (n == null && ch.endsWith("️")) n = nameOf.get(ch.substring(0, ch.length() - 1));
        return n;
    }

    /** Emoji whose aliases start with (then contain) q. */
    public List<Entry> search(String q, int max) {
        q = q.toLowerCase(Locale.ROOT);
        List<Entry> starts = new ArrayList<>(), contains = new ArrayList<>();
        for (Entry e : all) {
            boolean s = false, c = false;
            for (String n : e.names) { if (n.startsWith(q)) s = true; else if (n.contains(q)) c = true; }
            if (s) starts.add(e); else if (c) contains.add(e);
            if (starts.size() >= max) break;
        }
        starts.addAll(contains);
        return starts.size() > max ? starts.subList(0, max) : starts;
    }

    /** Replace :alias: with the emoji character (Discord clients do this before sending). */
    public String replaceAliases(String s) {
        if (s.indexOf(':') < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ':' ) {
                int close = s.indexOf(':', i + 1);
                if (close > i + 1 && close - i <= 40) {
                    String name = s.substring(i + 1, close);
                    String u = name.matches("[a-z0-9_+\\-]+") ? byName.get(name) : null;
                    if (u != null && !(i > 0 && s.charAt(i - 1) == '<') && !(i > 1 && s.charAt(i - 1) == 'a' && s.charAt(i - 2) == '<')) {
                        out.append(u);
                        i = close + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    // ---- which emoji can this phone draw? --------------------------------------------

    private static Set<String> unsupported(Context ctx, List<String[]> rows) {
        SharedPreferences sp = ctx.getSharedPreferences("emoji_support", Context.MODE_PRIVATE);
        String key = "v2/" + Build.FINGERPRINT + "/" + rows.size();
        Set<String> out = new HashSet<>();
        if (key.equals(sp.getString("key", null))) {
            String v = sp.getString("unsupported", "");
            if (v.length() > 0) out.addAll(Arrays.asList(v.split(" ")));
            return out;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(24);
        float base = p.measureText("😀"); // 😀, in every emoji font
        Bitmap bm = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        // code points no font has: whatever they draw is the "missing glyph" box (or nothing)
        List<int[]> tofus = new ArrayList<>();
        for (String probe : new String[] { "\uDB3F\uDFFD", "\uD83E\uDFFF", "\uD83F\uDFFE", "\uD83E\uDEFF" }) {
            tofus.add(render(p, probe, Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)));
        }
        for (String[] f : rows) {
            String ch = f[2];
            boolean ok;
            if (Build.VERSION.SDK_INT >= 23) {
                ok = p.hasGlyph(ch);
            } else if (p.measureText(ch) > base * 1.5f) {
                ok = false; // a sequence the font doesn't know is drawn as several glyphs side by side
            } else {
                int[] px = render(p, ch, bm);
                ok = colored(px); // the emoji font draws in colour; the missing-glyph box is plain
                if (!ok) {
                    ok = !blank(px);
                    for (int[] t : tofus) if (ok && Arrays.equals(px, t)) ok = false;
                }
            }
            if (!ok) out.add(ch);
        }
        StringBuilder sb = new StringBuilder();
        for (String s : out) { if (sb.length() > 0) sb.append(' '); sb.append(s); }
        sp.edit().putString("key", key).putString("unsupported", sb.toString()).apply();
        return out;
    }

    private static boolean colored(int[] px) {
        for (int c : px) {
            if ((c >>> 24) < 0x40) continue;
            int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
            if (Math.abs(r - g) > 24 || Math.abs(g - b) > 24 || Math.abs(r - b) > 24) return true;
        }
        return false;
    }

    private static boolean blank(int[] px) {
        for (int c : px) if ((c >>> 24) != 0) return false;
        return true;
    }

    private static int[] render(Paint p, String s, Bitmap bm) {
        bm.eraseColor(0);
        new Canvas(bm).drawText(s, 2, 26, p);
        int[] px = new int[bm.getWidth() * bm.getHeight()];
        bm.getPixels(px, 0, bm.getWidth(), 0, 0, bm.getWidth(), bm.getHeight());
        return px;
    }

    /** Recently used emoji, newest first. Custom ones are stored as "id:name[:a]". */
    public static List<String> recents(Context ctx) {
        String v = ctx.getSharedPreferences("emoji_support", Context.MODE_PRIVATE).getString("recent", "");
        List<String> l = new ArrayList<>();
        if (v.length() > 0) Collections.addAll(l, v.split("\n"));
        return l;
    }

    public static void addRecent(Context ctx, String token) {
        List<String> l = recents(ctx);
        l.remove(token);
        l.add(0, token);
        while (l.size() > 32) l.remove(l.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append('\n'); sb.append(s); }
        ctx.getSharedPreferences("emoji_support", Context.MODE_PRIVATE).edit().putString("recent", sb.toString()).apply();
    }
}
