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

    /** Play every video with the codec pack (when installed), not only ones the phone can't. */
    public boolean codecAlways() { return sp.getBoolean("codec_always", false); }
    public void setCodecAlways(boolean b) { sp.edit().putBoolean("codec_always", b).apply(); }

    /** Calls start on the speaker (the last choice made on the call screen). */
    public boolean callSpeaker() { return sp.getBoolean("call_speaker", false); }
    public void setCallSpeaker(boolean b) { sp.edit().putBoolean("call_speaker", b).apply(); }

    /** RNNoise on the microphone in calls. */
    public boolean noiseSuppression() { return sp.getBoolean("noise_suppression", true); }
    public void setNoiseSuppression(boolean b) { sp.edit().putBoolean("noise_suppression", b).apply(); }

    public boolean compactImages() { return sp.getBoolean("load_images", true); }
    public void setLoadImages(boolean b) { sp.edit().putBoolean("load_images", b).apply(); }

    // ---- look & feel -----------------------------------------------------------

    /** Pure black backgrounds for AMOLED screens like the S4's. */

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

    // ---- chat ----------------------------------------------------------------------------

    /** Swipe a message to the left to reply to it. */
    /** The floating screenshot button and where it sits (fractions of the free space, 0..1). */
    public boolean floatShot() { return sp.getBoolean("float_shot", true); }
    public void setFloatShot(boolean b) { sp.edit().putBoolean("float_shot", b).apply(); }
    public float floatX() { return sp.getFloat("float_x", 1f); }
    public float floatY() { return sp.getFloat("float_y", 0.6f); }
    public void setFloatPos(float x, float y) { sp.edit().putFloat("float_x", x).putFloat("float_y", y).apply(); }
    public boolean swipeReply() { return sp.getBoolean("swipe_reply", true); }
    public void setSwipeReply(boolean b) { sp.edit().putBoolean("swipe_reply", b).apply(); }

    /** Replies mention (ping) the author by default; can be toggled per reply. */
    public boolean replyPing() { return sp.getBoolean("reply_ping", true); }
    public void setReplyPing(boolean b) { sp.edit().putBoolean("reply_ping", b).apply(); }

    /** Tell others when I'm typing (5Cord-only switch to hide it). */
    public boolean sendTyping() { return sp.getBoolean("send_typing", true); }
    public void setSendTyping(boolean b) { sp.edit().putBoolean("send_typing", b).apply(); }

    /** Developer mode: "Copy ID" in menus. */
    public boolean copyIds() { return sp.getBoolean("copy_ids", false); }
    public void setCopyIds(boolean b) { sp.edit().putBoolean("copy_ids", b).apply(); }

    /** Server folders that are open in the server list (ids). Folders start closed, as on Discord. */
    public java.util.Set<String> openFolders() { return new java.util.HashSet<>(sp.getStringSet("open_folders", new java.util.HashSet<String>())); }
    public void setOpenFolders(java.util.Set<String> s) { sp.edit().putStringSet("open_folders", new java.util.HashSet<>(s)).apply(); }

    /** The version whose "What's new" was last shown (null = fresh install). */
    public String lastSeenVersion() { return sp.getString("last_seen_version", null); }
    public void setLastSeenVersion(String v) { sp.edit().putString("last_seen_version", v).apply(); }

    /** Unsent text per channel, kept like Discord's drafts. */
    public String draft(String channelId) { return sp.getString("draft_" + channelId, null); }
    public void setDraft(String channelId, String text) {
        if (text == null || text.trim().isEmpty()) sp.edit().remove("draft_" + channelId).apply();
        else sp.edit().putString("draft_" + channelId, text).apply();
    }

    /** Folded channel categories (ids). */
    public java.util.Set<String> collapsed() { return new java.util.HashSet<>(sp.getStringSet("collapsed", new java.util.HashSet<String>())); }
    public void setCollapsed(java.util.Set<String> s) { sp.edit().putStringSet("collapsed", new java.util.HashSet<>(s)).apply(); }

    // ---- notifications (5Cord extras) ----------------------------------------------------

    /** Quiet hours: notifications arrive silently between start and end (minutes of the day). */
    public boolean quietHours() { return sp.getBoolean("quiet_on", false); }
    public void setQuietHours(boolean b) { sp.edit().putBoolean("quiet_on", b).apply(); }
    public int quietStart() { return sp.getInt("quiet_start", 22 * 60); }
    public int quietEnd() { return sp.getInt("quiet_end", 7 * 60); }
    public void setQuietRange(int start, int end) { sp.edit().putInt("quiet_start", start).putInt("quiet_end", end).apply(); }

    /** Keyword alerts: comma-separated words that notify even without a mention. */
    public String keywords() { return sp.getString("keywords", ""); }
    public void setKeywords(String k) { sp.edit().putString("keywords", k).apply(); }

    // ---- accounts ----------------------------------------------------------------

    /** Saved accounts as JSON: [{id, username, global_name, avatar, token}]. */
    public org.json.JSONArray accounts() {
        try { return new org.json.JSONArray(sp.getString("accounts", "[]")); } catch (Exception e) { return new org.json.JSONArray(); }
    }
    public void setAccounts(org.json.JSONArray a) { sp.edit().putString("accounts", a.toString()).commit(); }

    /** Logout: wipe everything. */
    public void clearAll() { sp.edit().clear().commit(); }
}
