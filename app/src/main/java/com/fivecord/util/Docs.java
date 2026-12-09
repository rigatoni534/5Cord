package com.fivecord.util;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** CHANGELOG.md and ROADMAP.md, bundled in the app (copied from the repo at build time). */
public final class Docs {
    private Docs() {}

    public static String read(Context ctx, String name) {
        try {
            InputStream in = ctx.getAssets().open(name);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            in.close();
            return stripComments(bo.toString("UTF-8"));
        } catch (Exception e) {
            return "";
        }
    }

    static String stripComments(String s) { return s.replaceAll("(?s)<!--.*?-->\\n?", ""); }

    // ---- changelog ---------------------------------------------------------------------

    public static final class Release {
        public String version;
        public String body;
    }

    /** "## 3.4.0" sections, newest first. */
    public static List<Release> changelog(String md) {
        List<Release> out = new ArrayList<>();
        Release cur = null;
        StringBuilder sb = new StringBuilder();
        for (String line : md.split("\n")) {
            if (line.startsWith("## ")) {
                if (cur != null) { cur.body = sb.toString().trim(); out.add(cur); }
                cur = new Release();
                cur.version = line.substring(3).trim();
                sb.setLength(0);
            } else if (cur != null) sb.append(line).append('\n');
        }
        if (cur != null) { cur.body = sb.toString().trim(); out.add(cur); }
        return out;
    }

    // ---- roadmap -----------------------------------------------------------------------

    public static final int DONE = 2, PARTLY = 1, PLANNED = 0, NOT_PLANNED = -1;

    public static final class Item {
        public int status;
        public String text;
    }

    public static final class Area {
        public String name;
        public final List<Item> items = new ArrayList<>();
        /** 0..100 over the items that count (not-planned ones don't). -1 when nothing counts. */
        public int percent() { return Docs.percent(items); }
    }

    public static final class Roadmap {
        public String intro = "";
        public final List<Area> areas = new ArrayList<>();
        public int percent() {
            List<Item> all = new ArrayList<>();
            for (Area a : areas) all.addAll(a.items);
            return Docs.percent(all);
        }
        public int count(int status) {
            int n = 0;
            for (Area a : areas) for (Item i : a.items) if (i.status == status) n++;
            return n;
        }
    }

    private static final Pattern ITEM = Pattern.compile("^- \\[([ x~\\-])\\] (.+)$");

    public static Roadmap roadmap(String md) {
        Roadmap r = new Roadmap();
        Area cur = null;
        StringBuilder intro = new StringBuilder();
        for (String line : md.split("\n")) {
            if (line.startsWith("## ")) {
                cur = new Area();
                cur.name = line.substring(3).trim();
                r.areas.add(cur);
                continue;
            }
            Matcher m = ITEM.matcher(line.trim());
            if (m.matches() && cur != null) {
                Item it = new Item();
                char c = m.group(1).charAt(0);
                it.status = c == 'x' ? DONE : c == '~' ? PARTLY : c == '-' ? NOT_PLANNED : PLANNED;
                it.text = m.group(2).trim();
                cur.items.add(it);
            } else if (cur == null && !line.startsWith("# ") && line.trim().length() > 0) {
                intro.append(line.trim()).append('\n');
            }
        }
        r.intro = intro.toString().trim();
        return r;
    }

    static int percent(List<Item> items) {
        int total = 0, got = 0;
        for (Item i : items) {
            if (i.status == NOT_PLANNED) continue;
            total += 2;
            got += i.status;
        }
        return total == 0 ? -1 : Math.round(got * 100f / total);
    }
}
