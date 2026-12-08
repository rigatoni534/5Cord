package com.fivecord;

import android.content.Context;
import android.content.SharedPreferences;

/** All persistent settings live in one private SharedPreferences file. */
public final class Prefs {
    private static final String FILE = "fivecord";
    private final SharedPreferences sp;

    Prefs(Context ctx) {
        sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public String token() { return sp.getString("token", null); }
    public void setToken(String t) { sp.edit().putString("token", t).commit(); }

    public boolean notificationsEnabled() { return sp.getBoolean("notify_service", true); }
    public void setNotificationsEnabled(boolean b) { sp.edit().putBoolean("notify_service", b).apply(); }

    public boolean useIntents() { return sp.getBoolean("use_intents_v3", false); }
    public void setUseIntents(boolean b) { sp.edit().putBoolean("use_intents_v3", b).apply(); }

    public boolean autoUpdateCheck() { return sp.getBoolean("auto_update", true); }
    public void setAutoUpdateCheck(boolean b) { sp.edit().putBoolean("auto_update", b).apply(); }

    public long lastUpdateCheck() { return sp.getLong("last_update_check", 0); }
    public void setLastUpdateCheck(long t) { sp.edit().putLong("last_update_check", t).apply(); }

    public String skippedVersion() { return sp.getString("skipped_version", null); }
    public void setSkippedVersion(String v) { sp.edit().putString("skipped_version", v).apply(); }

    public String lastGuild() { return sp.getString("last_guild", null); }
    public void setLastGuild(String id) { sp.edit().putString("last_guild", id).apply(); }

    /** Profile pictures in the DM list and in DM / group DM chats. */
    public boolean dmAvatars() { return sp.getBoolean("dm_avatars", true); }
    public void setDmAvatars(boolean b) { sp.edit().putBoolean("dm_avatars", b).apply(); }

    public boolean compactImages() { return sp.getBoolean("load_images", true); }
    public void setLoadImages(boolean b) { sp.edit().putBoolean("load_images", b).apply(); }

    // ---- look & feel -----------------------------------------------------------

    /** Pure black backgrounds for AMOLED screens like the S4's. */
    public boolean amoled() { return sp.getBoolean("amoled", false); }
    public void setAmoled(boolean b) { sp.edit().putBoolean("amoled", b).commit(); }

    /** Text size as a percentage of the system font size (85..130). */
    public int textScale() { return sp.getInt("text_scale", 100); }
    public void setTextScale(int pct) { sp.edit().putInt("text_scale", pct).commit(); }

    /** Compact chat: no profile pictures, name and message on tighter rows. */
    public boolean compact() { return sp.getBoolean("compact", false); }
    public void setCompact(boolean b) { sp.edit().putBoolean("compact", b).apply(); }

    /** Play GIFs, animated stickers and GIF videos inline: 0 always, 1 on Wi-Fi only, 2 never. */
    public int gifMode() { return sp.getInt("gif_mode", 0); }
    public void setGifMode(int m) { sp.edit().putInt("gif_mode", m).apply(); }

    /** Data saver: on mobile data, pictures load only when tapped. */
    public boolean dataSaver() { return sp.getBoolean("data_saver", false); }
    public void setDataSaver(boolean b) { sp.edit().putBoolean("data_saver", b).apply(); }

    // ---- accounts ----------------------------------------------------------------

    /** Saved accounts as JSON: [{id, username, global_name, avatar, token}]. */
    public org.json.JSONArray accounts() {
        try { return new org.json.JSONArray(sp.getString("accounts", "[]")); } catch (Exception e) { return new org.json.JSONArray(); }
    }
    public void setAccounts(org.json.JSONArray a) { sp.edit().putString("accounts", a.toString()).commit(); }

    /** Logout: wipe everything. */
    public void clearAll() { sp.edit().clear().commit(); }
}
