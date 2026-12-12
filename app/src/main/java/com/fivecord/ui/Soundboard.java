package com.fivecord.ui;

import android.app.Activity;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Perms;
import com.fivecord.voice.Calls;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The soundboard in a call: this server's sounds and Discord's default ones. Tap one to play it for everyone. */
final class Soundboard {
    private Soundboard() {}

    static final class Sound {
        String id, name, emoji, guildId;
        double volume = 1;
    }

    /** Discord's default sounds, fetched once per run. */
    private static List<Sound> defaults;

    static void open(final Activity act) {
        final Calls calls = Calls.get();
        if (!calls.active()) return;
        Channel c = App.get(act).store.channel(calls.channelId());
        if (c != null && c.guildId != null && c.myPerms != -1 && !Perms.has(c.myPerms, Perms.USE_SOUNDBOARD)) {
            Toast.makeText(act, "You can't use the soundboard in this channel", Toast.LENGTH_SHORT).show();
            return;
        }
        final String gid = calls.guildId();
        final App app = App.get(act);
        final List<Sound> all = new ArrayList<>();
        final Runnable show = new Runnable() { @Override public void run() {
            if (act.isFinishing()) return;
            if (defaults != null) all.addAll(defaults);
            if (all.isEmpty()) { Toast.makeText(act, "No sounds to play", Toast.LENGTH_SHORT).show(); return; }
            BottomSheet sh = new BottomSheet(act).title("Soundboard");
            final List<String> labels = new ArrayList<>();
            Guild g = gid != null ? app.store.guild(gid) : null;
            for (Sound s : all) {
                String l = (s.emoji != null ? s.emoji + "  " : "") + s.name + (s.guildId != null && g != null ? "  ·  " + g.name : "");
                labels.add(l);
                sh.add(R.drawable.mi_campaign, l);
            }
            sh.show(new BottomSheet.OnPick() { @Override public void onPick(String label) {
                int i = labels.indexOf(label);
                if (i < 0) return;
                Sound s = all.get(i);
                calls.sendSound(s.id, s.guildId, s.volume);
            }});
        }};
        final Runnable loadDefaults = new Runnable() { @Override public void run() {
            if (defaults != null) { show.run(); return; }
            app.api.get("/soundboard-default-sounds", new Api.Callback() {
                @Override public void onResult(String body) {
                    try { defaults = parse(new JSONArray(body)); } catch (Exception e) { defaults = new ArrayList<>(); }
                    show.run();
                }
                @Override public void onError(ApiException e) { show.run(); }
            });
        }};
        if (gid == null) { loadDefaults.run(); return; }
        app.api.get("/guilds/" + gid + "/soundboard-sounds", new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONObject o = new JSONObject(body);
                    for (Sound s : parse(o.optJSONArray("items"))) { if (s.guildId == null) s.guildId = gid; all.add(s); }
                } catch (Exception ignored) {}
                loadDefaults.run();
            }
            @Override public void onError(ApiException e) { loadDefaults.run(); }
        });
    }

    static List<Sound> parse(JSONArray a) {
        List<Sound> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !o.optBoolean("available", true)) continue;
            Sound s = new Sound();
            s.id = User.str(o, "sound_id");
            s.name = o.optString("name", "Sound");
            s.emoji = User.str(o, "emoji_name");
            s.guildId = User.str(o, "guild_id");
            if ("0".equals(s.guildId)) s.guildId = null;
            s.volume = o.optDouble("volume", 1);
            if (s.id != null) out.add(s);
        }
        return out;
    }
}
