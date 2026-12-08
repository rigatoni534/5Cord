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
                if (a < 60) v = a + " seconds";
                else if (a < 3600) v = (a / 60) + " minutes";
                else if (a < 86400) v = (a / 3600) + " hours";
                else if (a < 86400L * 30) v = (a / 86400) + " days";
                else if (a < 86400L * 365) v = (a / (86400L * 30)) + " months";
                else v = (a / (86400L * 365)) + " years";
                return diff >= 0 ? "in " + v : v + " ago";
            }
            default: return DateFormat.getLongDateFormat(ctx).format(d) + " " + DateFormat.getTimeFormat(ctx).format(d);
        }
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
