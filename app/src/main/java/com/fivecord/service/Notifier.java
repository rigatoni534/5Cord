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
                .setContentTitle("12Cord")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(Notification.PRIORITY_MIN)
                .setContentIntent(PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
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
        if (c != null && c.isRequest()) return; // message requests wait quietly, like on Discord
        boolean dm = c != null ? c.isPrivate() : m.guildId == null;
        Guild g = store.guild(m.guildId);
        String keyword = null;
        if (!dm) {
            if (g != null && g.muted && !m.mentionIds.contains(store.me.id)) return;
            com.fivecord.model.NotifySettings ns = store.notifySettings(m.guildId);
            if (!ns.mobilePush) return;                    // "Mobile push notifications" off for this server
            int level = c != null ? store.notifyLevel(c) : ns.effective(m.channelId, null, g != null ? g.defaultNotifications : 1);
            if (level == com.fivecord.model.NotifySettings.NOTHING) return;
            boolean mentioned = store.mentionsMe(m, ns.suppressEveryone, ns.suppressRoles);
            if (level == com.fivecord.model.NotifySettings.MENTIONS && !mentioned) {
                // 5Cord keyword alerts: a word from the list, in a server that isn't muted
                keyword = g != null && g.muted ? null : matchKeyword(app.prefs.keywords(), m.content);
                if (keyword == null) return;
            }
        }
        boolean quiet = app.prefs.quietHours() && inQuietHours(app.prefs.quietStart(), app.prefs.quietEnd(), java.util.Calendar.getInstance());
        String who = store.displayName(m.guildId, m.author, m.nick);
        String text = Markdown.plain(m.content);
        if (text.length() == 0 && !m.attachments.isEmpty()) text = "[attachment]";
        String title;
        if (c != null && c.type == Channel.GROUP_DM) title = c.title();
        else if (dm) title = who;
        else title = (c != null ? c.title() : "#channel") + (g != null ? " (" + g.name + ")" : "");
        if (keyword != null) title = "\u201C" + keyword + "\u201D in " + title;

        List<String> l = lines.get(m.channelId);
        if (l == null) { l = new ArrayList<>(); lines.put(m.channelId, l); }
        l.add(dm && (c == null || c.type == Channel.DM) ? text : who + ": " + text);
        while (l.size() > 6) l.remove(0);

        Intent open = ChatActivity.intent(ctx, m.channelId, m.guildId, c != null ? c.title() : title);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(ctx, m.channelId.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.InboxStyle style = new Notification.InboxStyle();
        for (String s : l) style.addLine(s);
        Notification.Builder nb = builder(CH_MESSAGES);
        addActions(nb, m.channelId, m.guildId, c != null ? c.title() : title, c == null || c.canSendFromNotification());
        Notification n = nb
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(l.get(l.size() - 1))
                .setStyle(style)
                .setNumber(l.size())
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(quiet ? Notification.PRIORITY_LOW : Notification.PRIORITY_HIGH)
                .setDefaults(quiet ? Notification.DEFAULT_LIGHTS : Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE | Notification.DEFAULT_LIGHTS)
                .setColor(com.fivecord.util.Palette.get().accent)
                .setContentIntent(pi)
                .build();
        nm.notify(m.channelId, 2, n);
    }

    /** The last lines shown for a channel's notification (for the quick-reply popup). */
    public List<String> lines(String channelId) {
        List<String> l = lines.get(channelId);
        return l == null ? new ArrayList<String>() : new ArrayList<>(l);
    }

    /**
     * Reply and Mark as read. Android 7+ types the reply inside the notification (RemoteInput);
     * Android 5 and 6 can't, so Reply opens a small popup instead.
     */
    @SuppressWarnings("deprecation")
    private void addActions(Notification.Builder nb, String channelId, String guildId, String title, boolean canReply) {
        int rc = channelId.hashCode();
        if (canReply) {
            if (Build.VERSION.SDK_INT >= 24) {
                Intent ri = new Intent(ctx, NotifyActions.class).setAction(NotifyActions.ACTION_REPLY)
                        .putExtra(NotifyActions.EXTRA_CHANNEL, channelId);
                PendingIntent rp = PendingIntent.getBroadcast(ctx, rc, ri, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                android.app.RemoteInput in = new android.app.RemoteInput.Builder(NotifyActions.KEY_TEXT).setLabel("Reply to " + title).build();
                nb.addAction(new Notification.Action.Builder(R.drawable.mi_reply, "Reply", rp).addRemoteInput(in).build());
            } else {
                Intent qi = new Intent(ctx, com.fivecord.ui.QuickReplyActivity.class)
                        .putExtra(NotifyActions.EXTRA_CHANNEL, channelId).putExtra("guild_id", guildId)
                        .putExtra(com.fivecord.ui.QuickReplyActivity.EXTRA_TITLE, title)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY);
                nb.addAction(R.drawable.mi_reply, "Reply", PendingIntent.getActivity(ctx, rc, qi, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
        }
        Intent mi = new Intent(ctx, NotifyActions.class).setAction(NotifyActions.ACTION_READ).putExtra(NotifyActions.EXTRA_CHANNEL, channelId);
        nb.addAction(R.drawable.mi_mark_chat_read, "Mark as read", PendingIntent.getBroadcast(ctx, rc + 1, mi, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    /** A message reminder ("Remind me") is due. Opens the message when tapped. */
    @SuppressWarnings("deprecation")
    public void reminder(com.fivecord.Reminders.Item it) {
        Intent open = ChatActivity.intent(ctx, it.channelId, it.guildId, it.title != null ? it.title : "Reminder");
        open.putExtra(ChatActivity.EXTRA_JUMP, it.messageId);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(ctx, ("r" + it.messageId).hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = "Reminder" + (it.title != null ? " \u00B7 " + it.title : "");
        Notification n = builder(CH_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(it.text)
                .setStyle(new Notification.BigTextStyle().bigText(it.text))
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE | Notification.DEFAULT_LIGHTS)
                .setColor(com.fivecord.util.Palette.get().accent)
                .setContentIntent(pi)
                .build();
        nm.notify("reminder_" + it.messageId, 3, n);
    }

    /** The first keyword (comma-separated list) found as a whole word in text, or null. */
    public static String matchKeyword(String list, String text) {
        if (list == null || list.trim().isEmpty() || text == null || text.isEmpty()) return null;
        String low = text.toLowerCase(java.util.Locale.ROOT);
        for (String k : list.split(",")) {
            k = k.trim().toLowerCase(java.util.Locale.ROOT);
            if (k.isEmpty()) continue;
            int from = 0, at;
            while ((at = low.indexOf(k, from)) >= 0) {
                boolean startOk = at == 0 || !Character.isLetterOrDigit(low.charAt(at - 1));
                int end = at + k.length();
                boolean endOk = end >= low.length() || !Character.isLetterOrDigit(low.charAt(end));
                if (startOk && endOk) return k;
                from = at + 1;
            }
        }
        return null;
    }

    /** Is the time in cal inside [start, end) minutes-of-day (wrapping past midnight)? */
    public static boolean inQuietHours(int start, int end, java.util.Calendar cal) {
        int now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
        if (start == end) return false;
        return start < end ? now >= start && now < end : now >= start || now < end;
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
