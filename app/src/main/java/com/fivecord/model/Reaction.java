package com.fivecord.model;

import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * One reaction chip. Discord counts normal and super (burst) reactions with the same emoji
 * separately and shows them as separate chips, so a reaction from the API can become two of these.
 */
public final class Reaction {
    public Emoji emoji;
    public int count;
    public boolean me;
    /** A super reaction (Discord's "burst" type 1). */
    public boolean burst;
    /** Burst colors from the API (ARGB), or empty. */
    public int[] colors = new int[0];

    /** Adds the normal and/or super chips for one API reaction object to {@code out}. */
    public static void parseInto(JSONObject o, List<Reaction> out) {
        Emoji e = Emoji.parse(o.optJSONObject("emoji"), null);
        if (e == null) e = Emoji.unicode("?");
        JSONObject cd = o.optJSONObject("count_details");
        if (cd == null) {
            Reaction r = new Reaction();
            r.emoji = e;
            r.count = o.optInt("count", 0);
            r.me = o.optBoolean("me", false) || o.optBoolean("me_burst", false);
            out.add(r);
            return;
        }
        int normal = cd.optInt("normal", 0), burst = cd.optInt("burst", 0);
        if (normal > 0 || burst <= 0) {
            Reaction r = new Reaction();
            r.emoji = e;
            r.count = burst <= 0 && normal <= 0 ? o.optInt("count", 0) : normal;
            r.me = o.optBoolean("me", false);
            out.add(r);
        }
        if (burst > 0) {
            Reaction r = new Reaction();
            r.emoji = e;
            r.burst = true;
            r.count = burst;
            r.me = o.optBoolean("me_burst", false);
            r.colors = colors(o.optJSONArray("burst_colors"));
            out.add(r);
        }
    }

    public static int[] colors(JSONArray a) {
        if (a == null) return new int[0];
        int[] c = new int[a.length()];
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            try { c[n] = Color.parseColor(a.optString(i)); n++; } catch (Exception ignored) {}
        }
        int[] out = new int[n];
        System.arraycopy(c, 0, out, 0, n);
        return out;
    }

    /** Convenience for one chip (the normal one if there are both). */
    public static Reaction parse(JSONObject o) {
        java.util.ArrayList<Reaction> l = new java.util.ArrayList<>();
        parseInto(o, l);
        return l.get(0);
    }
}
