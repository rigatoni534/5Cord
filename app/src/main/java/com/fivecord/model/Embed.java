package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A rich embed (bots, link previews, videos). Image-only and GIF embeds become Attachments instead. */
public final class Embed {
    public static final class Field { public String name, value; public boolean inline; }

    public String type, url, title, description;
    public int color;               // 0 = none
    public String authorName, authorUrl, authorIcon;
    public String providerName;
    public String footerText, footerIcon;
    public String timestamp;
    public Attachment thumbnail, image;
    public boolean video;           // has a playable video (YouTube etc.): show thumbnail with a play mark
    public final List<Field> fields = new ArrayList<>();

    public static Embed parse(JSONObject e, String idBase) {
        Embed x = new Embed();
        x.type = e.optString("type", "rich");
        x.url = User.str(e, "url");
        x.title = User.str(e, "title");
        x.description = User.str(e, "description");
        x.color = e.optInt("color", 0);
        JSONObject a = e.optJSONObject("author");
        if (a != null) { x.authorName = User.str(a, "name"); x.authorUrl = User.str(a, "url"); x.authorIcon = User.str(a, "proxy_icon_url"); if (x.authorIcon == null) x.authorIcon = User.str(a, "icon_url"); }
        JSONObject p = e.optJSONObject("provider");
        if (p != null) x.providerName = User.str(p, "name");
        JSONObject f = e.optJSONObject("footer");
        if (f != null) { x.footerText = User.str(f, "text"); x.footerIcon = User.str(f, "proxy_icon_url"); if (x.footerIcon == null) x.footerIcon = User.str(f, "icon_url"); }
        x.timestamp = User.str(e, "timestamp");
        x.thumbnail = img(e.optJSONObject("thumbnail"), idBase + "t");
        x.image = img(e.optJSONObject("image"), idBase + "i");
        x.video = e.optJSONObject("video") != null;
        JSONArray fa = e.optJSONArray("fields");
        if (fa != null) for (int i = 0; i < fa.length() && i < 25; i++) {
            JSONObject fo = fa.optJSONObject(i);
            if (fo == null) continue;
            Field fl = new Field();
            fl.name = fo.optString("name", "");
            fl.value = fo.optString("value", "");
            fl.inline = fo.optBoolean("inline", false);
            x.fields.add(fl);
        }
        return x;
    }

    static Attachment img(JSONObject o, String id) {
        if (o == null || User.str(o, "url") == null) return null;
        Attachment a = new Attachment();
        a.id = id;
        a.filename = "image";
        a.url = User.str(o, "url");
        a.proxyUrl = User.str(o, "proxy_url");
        a.width = o.optInt("width", 0);
        a.height = o.optInt("height", 0);
        a.contentType = "image/embed";
        return a;
    }

    public boolean isEmpty() {
        return title == null && description == null && authorName == null && fields.isEmpty()
                && image == null && thumbnail == null && footerText == null;
    }
}
