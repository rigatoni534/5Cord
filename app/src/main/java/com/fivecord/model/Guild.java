package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Guild {
    public String id;
    public String name;
    public String icon;
    public String ownerId;
    public boolean unavailable;
    public boolean muted;
    public final Map<String, Role> roles = new HashMap<>();
    public final List<Channel> channels = new ArrayList<>();
    /** Current user's member info in this guild (null until known). */
    public List<String> myRoles;
    public String myNick;

    public static Guild parse(JSONObject o) {
        Guild g = new Guild();
        g.id = o.optString("id");
        g.unavailable = o.optBoolean("unavailable", false);
        JSONObject props = o.optJSONObject("properties"); // newer READY shape
        JSONObject src = props != null ? props : o;
        g.name = src.optString("name", o.optString("name", "Server"));
        g.icon = User.str(src, "icon");
        g.ownerId = User.str(src, "owner_id");
        if (g.ownerId == null) g.ownerId = User.str(o, "owner_id");
        JSONArray roles = o.optJSONArray("roles");
        if (roles != null) for (int i = 0; i < roles.length(); i++) {
            JSONObject r = roles.optJSONObject(i);
            if (r != null) { Role role = Role.parse(r); g.roles.put(role.id, role); }
        }
        JSONArray chans = o.optJSONArray("channels");
        if (chans != null) for (int i = 0; i < chans.length(); i++) {
            JSONObject c = chans.optJSONObject(i);
            if (c != null) g.channels.add(Channel.parse(c, g.id));
        }
        return g;
    }

    public String iconUrl(int size) {
        if (icon == null) return null;
        return "https://cdn.discordapp.com/icons/" + id + "/" + icon + ".png?size=" + size;
    }

    public String initials() {
        if (name == null) return "?";
        StringBuilder sb = new StringBuilder();
        for (String w : name.trim().split("\\s+")) {
            if (w.length() > 0 && sb.length() < 3) sb.appendCodePoint(w.codePointAt(0));
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    public Channel channel(String id) {
        for (Channel c : channels) if (c.id.equals(id)) return c;
        return null;
    }
}
