package com.fivecord.model;

import org.json.JSONObject;

public final class Attachment {
    public String id;
    public String filename;
    public String url;
    public String proxyUrl;
    public String contentType;
    public int width, height;
    public long size;
    public String videoUrl;  // GIF embeds (Tenor/Giphy): looping MP4
    public String linkUrl;   // page the embed came from

    public static Attachment parse(JSONObject o) {
        Attachment a = new Attachment();
        a.id = o.optString("id");
        a.filename = o.optString("filename", "file");
        a.url = User.str(o, "url");
        a.proxyUrl = User.str(o, "proxy_url");
        a.contentType = User.str(o, "content_type");
        a.width = o.optInt("width", 0);
        a.height = o.optInt("height", 0);
        a.size = o.optLong("size", 0);
        return a;
    }

    public boolean isGifv() { return "image/gifv".equals(contentType); }

    public boolean isImage() {
        if (contentType != null) return contentType.startsWith("image/");
        String f = filename.toLowerCase(java.util.Locale.ROOT);
        return width > 0 && (f.endsWith(".png") || f.endsWith(".jpg") || f.endsWith(".jpeg")
                || f.endsWith(".gif") || f.endsWith(".webp"));
    }

    /** Resized image through Discord's media proxy (keeps downloads tiny). */
    public String sized(int maxW, int maxH) {
        String base = proxyUrl != null ? proxyUrl : url;
        if (base == null) return null;
        int w = width, h = height;
        if (w <= 0 || h <= 0) { w = maxW; h = maxH; }
        float s = Math.min(1f, Math.min(maxW / (float) w, maxH / (float) h));
        int tw = Math.max(1, Math.round(w * s)), th = Math.max(1, Math.round(h * s));
        String sep = base.indexOf('?') >= 0 ? "&" : "?";
        // format=png avoids animated/WebP-heavy variants old devices decode slowly
        return base + sep + "width=" + tw + "&height=" + th;
    }
}
