package com.fivecord.model;

import com.fivecord.util.Perms;

import org.json.JSONObject;

public final class Overwrite {
    public String id;
    public int type; // 0 = role, 1 = member
    public long allow;
    public long deny;

    public static Overwrite parse(JSONObject o) {
        Overwrite w = new Overwrite();
        w.id = o.optString("id");
        Object t = o.opt("type");
        w.type = "member".equals(t) || Integer.valueOf(1).equals(t) ? 1 : 0;
        w.allow = Perms.parse(o.optString("allow", "0"));
        w.deny = Perms.parse(o.optString("deny", "0"));
        return w;
    }
}
