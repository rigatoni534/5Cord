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
    /** Voice messages: length and Discord's loudness bars (base64, one byte each). */
    public float durationSecs;
    public String waveform;
    public boolean voice;
    /** Alt text. */
    public String description;
    /** Discord attachment flags: 1 clip, 8 spoiler. */
    public int flags;
    /** Clips: the clip's title and who was in it. */
    public String title;
    public final java.util.List<String> clipPeople = new java.util.ArrayList<>();
    public static final int FLAG_CLIP = 1, FLAG_SPOILER = 8;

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
        a.durationSecs = (float) o.optDouble("duration_secs", 0);
        a.waveform = User.str(o, "waveform");
        a.voice = a.waveform != null;
        a.description = User.str(o, "description");
        a.flags = o.optInt("flags", 0);
        a.title = User.str(o, "title");
        org.json.JSONArray cp = o.optJSONArray("clip_participants");
        for (int i = 0; cp != null && i < cp.length(); i++) {
            JSONObject u = cp.optJSONObject(i);
            if (u == null) continue;
            String n = User.str(u, "global_name");
            if (n == null) n = User.str(u, "username");
            if (n != null) a.clipPeople.add(n);
        }
        return a;
    }

    public boolean isSpoiler() { return (filename != null && filename.startsWith("SPOILER_")) || (flags & FLAG_SPOILER) != 0; }
    public boolean isClip() { return (flags & FLAG_CLIP) != 0; }

    public boolean isGifv() { return "image/gifv".equals(contentType); }

    /** A real .gif file (attachment or image link) that can be animated inline. */
    public boolean isGif() {
        if ("image/gif".equals(contentType)) return true;
        if (filename != null && filename.toLowerCase(java.util.Locale.ROOT).endsWith(".gif")) return true;
        if ("image/embed".equals(contentType) && url != null) {
            String u = url.toLowerCase(java.util.Locale.ROOT);
            int q = u.indexOf('?');
            if (q >= 0) u = u.substring(0, q);
            return u.endsWith(".gif");
        }
        return false;
    }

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
