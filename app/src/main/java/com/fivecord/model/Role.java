package com.fivecord.model;

import com.fivecord.util.Perms;

import org.json.JSONObject;

public final class Role {
    public String id;
    public String name;
    public int color;
    public int position;
    public long permissions;
    public boolean mentionable;
    /** Shown apart in the member list; managed = belongs to a bot or integration (can't be edited). */
    public boolean hoist, managed;

    public static Role parse(JSONObject o) {
        Role r = new Role();
        r.id = o.optString("id");
        r.name = o.optString("name");
        r.color = o.optInt("color", 0);
        r.position = o.optInt("position", 0);
        r.permissions = Perms.parse(o.optString("permissions", "0"));
        r.mentionable = o.optBoolean("mentionable", false);
        r.hoist = o.optBoolean("hoist", false);
        r.managed = o.optBoolean("managed", false);
        return r;
    }
}
