package com.fivecord.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import com.fivecord.R;
import com.fivecord.voice.Calls;

/**
 * Foreground service for the length of a call (or an incoming ring): keeps the process,
 * the gateway and the audio threads alive with the screen off, and carries the call
 * notification with its Accept / Decline / Mute / Hang up actions.
 */
public final class CallService extends Service {
    public static final int CALL_ID = 4;
    private static final String CH_RING = "calls_incoming";
    private static final String CH_CALL = "calls_ongoing";
    private static final String A_ACCEPT = "accept", A_DECLINE = "decline", A_HANGUP = "hangup", A_MUTE = "mute", A_SPEAKER = "speaker", A_DEAFEN = "deafen";

    private static boolean running;
    private String shownKey;

    public static void start(Context c) {
        c.startService(new Intent(c, CallService.class));
    }

    public static void stop(Context c) {
        if (running) c.stopService(new Intent(c, CallService.class));
    }

    /** Refresh the notification after a state change. */
    public static void update(Context c) {
        if (running && Calls.get().active()) c.startService(new Intent(c, CallService.class));
    }

    public static boolean running() { return running; }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ring = new NotificationChannel(CH_RING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH);
            ring.setSound(null, null);       // Calls plays the ringtone itself
            NotificationChannel call = new NotificationChannel(CH_CALL, "Ongoing call", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ring);
            nm.createNotificationChannel(call);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Calls calls = Calls.get();
        String a = intent == null ? null : intent.getAction();
        if (A_ACCEPT.equals(a)) {
            calls.accept();
            startActivity(calls.screen());
        } else if (A_DECLINE.equals(a)) {
            calls.decline();
        } else if (A_HANGUP.equals(a)) {
            calls.hangUp();
        } else if (A_MUTE.equals(a)) {
            calls.setMuted(!calls.muted());
        } else if (A_DEAFEN.equals(a)) {
            calls.setDeafened(!calls.deafened());
        } else if (A_SPEAKER.equals(a)) {
            calls.setSpeaker(!calls.speaker());
        }
        if (!calls.active()) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        // Only re-post when something the notification shows changed (not every timer tick).
        String key = calls.state() + "|" + calls.muted() + "|" + calls.speaker() + "|" + calls.title()
                + "|" + calls.participants().size();
        if (!key.equals(shownKey)) {
            shownKey = key;
            startForeground(CALL_ID, build(calls));
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private Notification build(Calls calls) {
        boolean ringing = calls.state() == Calls.State.INCOMING;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, ringing ? CH_RING : CH_CALL)
                : new Notification.Builder(this);
        String name = calls.title();
        PendingIntent screen = PendingIntent.getActivity(this, 0, calls.screen(), PendingIntent.FLAG_UPDATE_CURRENT);
        b.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(name)
                .setContentIntent(screen)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (ringing) {
            b.setContentText(calls.isGroup() ? "Incoming group call" : "Incoming voice call")
                    .setPriority(Notification.PRIORITY_MAX)
                    .setFullScreenIntent(screen, true)
                    .addAction(R.drawable.mi_call_end, "Decline", action(A_DECLINE))
                    .addAction(R.drawable.mi_call, "Accept", action(A_ACCEPT));
        } else {
            int n = calls.participants().size();
            String what = calls.state() == Calls.State.CONNECTED
                    ? (calls.isGroup() ? "In a call with " + (n + 1) + " people" : "In a call")
                    : calls.statusLine();
            if (calls.deafened()) what += " · deafened";
            else if (calls.muted()) what += " · muted";
            b.setContentText(what)
                    .setPriority(Notification.PRIORITY_DEFAULT)
                    .setUsesChronometer(calls.state() == Calls.State.CONNECTED)
                    .setWhen(calls.talkingSince() > 0 ? calls.talkingSince() : System.currentTimeMillis())
                    .addAction(calls.muted() ? R.drawable.mi_mic : R.drawable.mi_mic_off,
                            calls.muted() ? "Unmute" : "Mute", action(A_MUTE))
                    .addAction(calls.deafened() ? R.drawable.mi_headset : R.drawable.mi_headset_off,
                            calls.deafened() ? "Undeafen" : "Deafen", action(A_DEAFEN))
                    .addAction(R.drawable.mi_call_end, "Hang up", action(A_HANGUP));
        }
        return b.build();
    }

    private PendingIntent action(String a) {
        Intent i = new Intent(this, CallService.class).setAction(a);
        return PendingIntent.getService(this, a.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
