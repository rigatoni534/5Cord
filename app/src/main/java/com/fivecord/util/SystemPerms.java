package com.fivecord.util;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

/** The things Android 12+ lets the user decide: notifications, exact alarms, battery optimization. */
public final class SystemPerms {
    private SystemPerms() {}

    public static final int REQ_NOTIFY = 91;

    /**
     * Android 13+: ask for notifications. Automatically only once (first start, if background
     * notifications are on); from Settings, again, or to the system page if Android won't ask.
     */
    public static void notifications(Activity a, boolean fromSettings) {
        if (Build.VERSION.SDK_INT < 33) {
            if (fromSettings) openAppNotifications(a);
            return;
        }
        if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences sp = a.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        if (!fromSettings) {
            if (sp.getBoolean("asked_notify", false) || !sp.getBoolean("notify_service", true) || sp.getString("token", null) == null) return;
            sp.edit().putBoolean("asked_notify", true).apply();
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            return;
        }
        if (a.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) || !sp.getBoolean("asked_notify", false)) {
            sp.edit().putBoolean("asked_notify", true).apply();
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        } else {
            openAppNotifications(a);  // denied twice: only the system page can turn them on now
        }
    }

    public static void openAppNotifications(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
        } catch (Exception e) {
            Toast.makeText(a, "Open Android Settings → Apps → 12Cord → Notifications", Toast.LENGTH_LONG).show();
        }
    }

    public static void exactAlarms(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            Toast.makeText(a, "Open Android Settings → Apps → 12Cord → Alarms & reminders", Toast.LENGTH_LONG).show();
        }
    }

    @android.annotation.SuppressLint("BatteryLife")
    public static void battery(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            try { a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Exception e2) { Toast.makeText(a, "Open Android Settings → Battery to change this", Toast.LENGTH_LONG).show(); }
        }
    }
}
