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

    public boolean useIntents() { return sp.getBoolean("use_intents", true); }
    public void setUseIntents(boolean b) { sp.edit().putBoolean("use_intents", b).apply(); }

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

    /** Logout: wipe everything. */
    public void clearAll() { sp.edit().clear().commit(); }
}
