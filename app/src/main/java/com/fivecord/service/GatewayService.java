package com.fivecord.service;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import com.fivecord.App;

/**
 * Optional foreground service that keeps the gateway open while the app is in
 * the background so DMs / mentions can be notified. A wake-up alarm at the
 * heartbeat interval keeps the connection alive through deep sleep.
 */
public final class GatewayService extends Service {
    private static final String ACTION_KEEPALIVE = "com.twelvecord.KEEPALIVE";
    private PowerManager.WakeLock wl;

    @Override public void onCreate() {
        super.onCreate();
        App app = App.get(this);
        app.setServiceRunning(true);
        // Android 14 asks what a foreground service is for: keeping the Discord connection open is a
        // "special use" (declared in the manifest); Android 12 and 13 call it data sync.
        android.app.Notification n = app.notifier.serviceNotification("Listening for DMs and mentions");
        if (Build.VERSION.SDK_INT >= 34) startForeground(Notifier.SERVICE_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(Notifier.SERVICE_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "5cord:heartbeat");
        wl.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        App app = App.get(this);
        if (!app.loggedIn() || !app.prefs.notificationsEnabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_KEEPALIVE.equals(intent.getAction())) {
            wl.acquire(10_000); // just long enough to send a heartbeat / start a reconnect
            app.gateway.heartbeatIfDue();
        } else {
            app.connectIfLoggedIn();
        }
        scheduleKeepAlive(app);
        return START_STICKY;
    }

    private void scheduleKeepAlive(App app) {
        long interval = app.gateway.heartbeatInterval();
        if (interval <= 0) interval = 41_250;
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        long at = SystemClock.elapsedRealtime() + interval;
        PendingIntent pi = keepAliveIntent();
        com.fivecord.util.Alarms.at(am, AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
    }

    private PendingIntent keepAliveIntent() {
        Intent i = new Intent(this, GatewayService.class).setAction(ACTION_KEEPALIVE);
        return PendingIntent.getService(this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public void onDestroy() {
        super.onDestroy();
        ((AlarmManager) getSystemService(Context.ALARM_SERVICE)).cancel(keepAliveIntent());
        if (wl.isHeld()) wl.release();
        App app = App.get(this);
        app.setServiceRunning(false);
        if (!app.isForeground()) app.gateway.pause();
        stopForeground(true);
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
