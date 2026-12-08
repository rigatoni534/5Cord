package com.fivecord.util;

public final class Snowflake {
    private Snowflake() {}
    public static final long DISCORD_EPOCH = 1420070400000L;

    /** Numeric compare of two snowflake strings; null sorts first. */
    public static int compare(String a, String b) {
        if (a == null) return b == null ? 0 : -1;
        if (b == null) return 1;
        if (a.length() != b.length()) return a.length() < b.length() ? -1 : 1;
        return a.compareTo(b);
    }

    public static long time(String id) {
        try { return (Long.parseLong(id) >>> 22) + DISCORD_EPOCH; } catch (Exception e) { return 0; }
    }

    /** A nonce-like snowflake for "now" (used for message nonces). */
    public static String now() {
        return Long.toString((System.currentTimeMillis() - DISCORD_EPOCH) << 22);
    }
}
