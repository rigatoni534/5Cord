package com.fivecord.util;

import android.content.Context;
import android.text.format.DateFormat;

import java.util.Calendar;
import java.util.Date;

public final class TimeFmt {
    private TimeFmt() {}

    public static String message(Context ctx, long ms) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        String time = DateFormat.getTimeFormat(ctx).format(new Date(ms));
        if (sameDay(now, t)) return "Today at " + time;
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, t)) return "Yesterday at " + time;
        return DateFormat.getDateFormat(ctx).format(new Date(ms)) + " " + time;
    }

    /** Long date and time, e.g. for "Last edited". */
    public static String full(Context ctx, long ms) { return stamp(ctx, ms, 'F'); }

    /** For reminders: "today at 5:30 PM", "tomorrow at 9:00 AM", "Mon, Dec 14 at 9:00 AM". */
    public static String reminder(long ms) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        String time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new Date(ms));
        if (sameDay(now, t)) return "today at " + time;
        now.add(Calendar.DAY_OF_YEAR, 1);
        if (sameDay(now, t)) return "tomorrow at " + time;
        return new java.text.SimpleDateFormat("EEE, MMM d", java.util.Locale.getDefault()).format(new Date(ms)) + " at " + time;
    }

    /** Discord <t:unix:style> timestamps. */
    public static String stamp(Context ctx, long ms, char style) {
        Date d = new Date(ms);
        switch (style) {
            case 't': return DateFormat.getTimeFormat(ctx).format(d);
            case 'd': return DateFormat.getDateFormat(ctx).format(d);
            case 'R': {
                long diff = (ms - System.currentTimeMillis()) / 1000;
                long a = Math.abs(diff);
                String v;
                if (a < 60) v = count(a, "second");
                else if (a < 3600) v = count(a / 60, "minute");
                else if (a < 86400) v = count(a / 3600, "hour");
                else if (a < 86400L * 30) v = count(a / 86400, "day");
                else if (a < 86400L * 365) v = count(a / (86400L * 30), "month");
                else v = count(a / (86400L * 365), "year");
                return diff >= 0 ? "in " + v : v + " ago";
            }
            default: return DateFormat.getLongDateFormat(ctx).format(d) + " " + DateFormat.getTimeFormat(ctx).format(d);
        }
    }

    /** 30 -> "30s", 300 -> "5m", 3600 -> "1h", 5400 -> "1h 30m". */
    /** A call's length in words: "a few seconds", "1 minute", "25 minutes", "1 hour 5 minutes". */
    public static String callLength(long ms) {
        long min = Math.round(ms / 60000.0);
        if (ms < 45000) return "a few seconds";
        if (min < 60) return min + (min == 1 ? " minute" : " minutes");
        long h = min / 60, mm = min % 60;
        return h + (h == 1 ? " hour" : " hours") + (mm == 0 ? "" : " " + mm + (mm == 1 ? " minute" : " minutes"));
    }

    public static String duration(int sec) {
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m" + (sec % 60 != 0 ? " " + sec % 60 + "s" : "");
        return (sec / 3600) + "h" + (sec % 3600 / 60 != 0 ? " " + sec % 3600 / 60 + "m" : "");
    }

    /** ISO-8601 from the API ("2026-12-08T01:00:00.123456+00:00" or "...Z") to epoch ms, or 0. */
    public static long parseIso(String s) {
        if (s == null || s.length() < 19) return 0;
        try {
            String base = s.substring(0, 19);
            String zone = "+0000";
            int z = Math.max(s.lastIndexOf('+'), s.lastIndexOf('-'));
            if (z > 18) zone = s.substring(z).replace(":", "");
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.US);
            return f.parse(base + zone).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private static String count(long n, String unit) { return n + " " + unit + (n == 1 ? "" : "s"); }
}
