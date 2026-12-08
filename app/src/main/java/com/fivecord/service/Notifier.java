package com.fivecord.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.ui.ChatActivity;
import com.fivecord.ui.MainActivity;
import com.fivecord.util.Markdown;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Posts one notification per channel for DMs and mentions of the user. */
public final class Notifier {
    public static final String CH_MESSAGES = "messages";
    public static final String CH_SERVICE = "service";
    public static final int SERVICE_ID = 1;

    private final Context ctx;
    private final NotificationManager nm;
    private final Map<String, List<String>> lines = new HashMap<>();

    public Notifier(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel m = new NotificationChannel(CH_MESSAGES, "Messages & mentions", NotificationManager.IMPORTANCE_HIGH);
            NotificationChannel s = new NotificationChannel(CH_SERVICE, "Background connection", NotificationManager.IMPORTANCE_MIN);
            s.setShowBadge(false);
            nm.createNotificationChannel(m);
            nm.createNotificationChannel(s);
        }
    }

    @SuppressWarnings("deprecation")
    Notification.Builder builder(String channel) {
        if (Build.VERSION.SDK_INT >= 26) return new Notification.Builder(ctx, channel);
        return new Notification.Builder(ctx);
    }

    @SuppressWarnings("deprecation")
    public Notification serviceNotification(String text) {
        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return builder(CH_SERVICE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("5Cord")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(Notification.PRIORITY_MIN)
                .setContentIntent(PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
    }

    /** Called on the main thread for every MESSAGE_CREATE. */
    @SuppressWarnings("deprecation")
    public void onMessage(Message m, boolean appInForeground) {
        App app = App.get(ctx);
        Store store = app.store;
        if (store.me == null || m.author == null || m.author.id.equals(store.me.id)) return;
        if (appInForeground) return; // badges cover it while the app is open
        if ("dnd".equals(store.myStatus)) return; // Do Not Disturb: no pop-ups, as on Discord
        Channel c = store.channel(m.channelId);
        if (c != null && c.muted) return;
        boolean dm = c != null ? c.isPrivate() : m.guildId == null;
        Guild g = store.guild(m.guildId);
        if (!dm) {
            if (g != null && g.muted && !m.mentionIds.contains(store.me.id)) return;
            if (!store.mentionsMe(m)) return;
        }
        String who = store.displayName(m.guildId, m.author, m.nick);
        String text = Markdown.plain(m.content);
        if (text.length() == 0 && !m.attachments.isEmpty()) text = "[attachment]";
        String title;
        if (c != null && c.type == Channel.GROUP_DM) title = c.title();
        else if (dm) title = who;
        else title = (c != null ? c.title() : "#channel") + (g != null ? " (" + g.name + ")" : "");

        List<String> l = lines.get(m.channelId);
        if (l == null) { l = new ArrayList<>(); lines.put(m.channelId, l); }
        l.add(dm && (c == null || c.type == Channel.DM) ? text : who + ": " + text);
        while (l.size() > 6) l.remove(0);

        Intent open = ChatActivity.intent(ctx, m.channelId, m.guildId, c != null ? c.title() : title);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(ctx, m.channelId.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.InboxStyle style = new Notification.InboxStyle();
        for (String s : l) style.addLine(s);
        Notification n = builder(CH_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(l.get(l.size() - 1))
                .setStyle(style)
                .setNumber(l.size())
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE | Notification.DEFAULT_LIGHTS)
                .setColor(0xFF5865F2)
                .setContentIntent(pi)
                .build();
        nm.notify(m.channelId, 2, n);
    }

    public void cancel(String channelId) {
        if (channelId == null) return;
        lines.remove(channelId);
        nm.cancel(channelId, 2);
    }

    public void cancelAll() {
        lines.clear();
        nm.cancelAll();
    }
}
