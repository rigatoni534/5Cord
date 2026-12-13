package com.fivecord.util;

import android.app.AlarmManager;
import android.app.PendingIntent;

/**
 * Android 12+ only allows exact alarms when the user lets the app ("Alarms & reminders").
 * With it: exact, even in Doze. Without it: the closest Android allows (it may run a little late).
 */
public final class Alarms {
    private Alarms() {}

    public static void at(AlarmManager am, int type, long at, PendingIntent pi) {
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(type, at, pi);
        else am.setAndAllowWhileIdle(type, at, pi);
    }
}
