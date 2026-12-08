package com.fivecord;

import android.content.Context;

import com.fivecord.model.Attachment;
import com.fivecord.model.Message;
import com.fivecord.model.User;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 5Cord bookmarks: messages saved on this phone (per account) to find again later. Nothing is
 * sent to Discord. Stored as a small JSON file with the parts needed to show and jump to them.
 */
public final class Bookmarks {
    private static final int MAX = 500;
    private final Context ctx;

    public Bookmarks(Context c) { ctx = c.getApplicationContext(); }

    private File file() {
        String acc = App.get(ctx).accountId();
        File dir = new File(ctx.getFilesDir(), "bookmarks");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, (acc != null ? acc : "default") + ".json");
    }

    private synchronized JSONArray read() {
        File f = file();
        if (!f.exists()) return new JSONArray();
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) f.length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            in.close();
            return new JSONArray(new String(b, "UTF-8"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private synchronized void write(JSONArray a) {
        try {
            File tmp = new File(file().getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(a.toString().getBytes("UTF-8"));
            out.close();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file());
        } catch (Exception ignored) {}
    }

    public boolean has(String messageId) {
        JSONArray a = read();
        for (int i = 0; i < a.length(); i++) if (messageId.equals(a.optJSONObject(i).optString("id"))) return true;
        return false;
    }

    /** Save or remove; returns true if it is bookmarked afterwards. */
    public boolean toggle(Message m) {
        JSONArray a = read(), out = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (m.id.equals(o.optString("id"))) removed = true; else out.put(o);
        }
        if (!removed) {
            JSONArray n = new JSONArray();
            n.put(toJson(m));
            for (int i = 0; i < out.length() && n.length() < MAX; i++) n.put(out.opt(i));
            out = n;
        }
        write(out);
        return !removed;
    }

    /** Newest first. */
    public List<Message> list() {
        JSONArray a = read();
        List<Message> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Message m = Message.parse(o);
            m.guildId = User.str(o, "guild_id");
            m.nick = User.str(o, "x_nick");
            // the poll itself isn't kept (its votes change); show its question instead
            if ((m.content == null || m.content.isEmpty()) && o.has("x_poll")) m.content = "\uD83D\uDCCA " + o.optString("x_poll");
            l.add(m);
        }
        return l;
    }

    static JSONObject toJson(Message m) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", m.id).put("channel_id", m.channelId).put("content", m.content != null ? m.content : "")
                    .put("saved_at", System.currentTimeMillis());
            if (m.guildId != null) o.put("guild_id", m.guildId);
            if (m.nick != null) o.put("x_nick", m.nick);
            if (m.author != null) {
                User u = m.author;
                JSONObject a = new JSONObject().put("id", u.id).put("username", u.username);
                if (u.globalName != null) a.put("global_name", u.globalName);
                if (u.avatar != null) a.put("avatar", u.avatar);
                if (u.discriminator != null) a.put("discriminator", u.discriminator);
                o.put("author", a);
            }
            JSONArray at = new JSONArray();
            for (Attachment x : m.attachments) {
                if (x.contentType != null && (x.contentType.equals("image/embed") || x.contentType.equals("image/gifv"))) continue;
                JSONObject j = new JSONObject().put("id", x.id).put("filename", x.filename).put("size", x.size)
                        .put("width", x.width).put("height", x.height);
                if (x.url != null) j.put("url", x.url);
                if (x.proxyUrl != null) j.put("proxy_url", x.proxyUrl);
                if (x.contentType != null) j.put("content_type", x.contentType);
                at.put(j);
            }
            o.put("attachments", at);
            JSONArray st = new JSONArray();
            for (com.fivecord.model.Sticker x : m.stickers) {
                st.put(new JSONObject().put("id", x.id).put("name", x.name).put("format_type", x.format));
            }
            if (st.length() > 0) o.put("sticker_items", st);
            if (m.poll != null) o.put("x_poll", m.poll.question);
            if (m.components != null) o.put("components", m.components).put("flags", m.flags & Message.FLAG_COMPONENTS_V2);
        } catch (Exception ignored) {}
        return o;
    }
}
