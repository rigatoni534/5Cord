package com.fivecord.service;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.fivecord.App;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Snowflake;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Notifications without a "Listening for notifications" notification: instead of a foreground
 * service holding the gateway open, Android runs this job about every 15 minutes (when there is a
 * network). It connects, reads which DMs and mentions are unread since the last look, fetches just
 * those few channels' newest messages (through the rate-limited client) and posts the usual
 * notifications, then lets the connection go. While 12Cord is open, or for a minute after, the
 * live gateway notifies at once as before.
 */
public final class CatchUpJob extends JobService {
    private static final int JOB_ID = 1201;
    private static final String MARK = "catchup_mark";
    private static final int MAX_CHANNELS = 8;
    private static final long READY_TIMEOUT_MS = 40_000;

    private final Handler main = new Handler(Looper.getMainLooper());

    /** Schedule (or cancel) the periodic check according to the user's setting. */
    public static void sync(Context c) {
        App app = App.get(c);
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        boolean want = app.prefs.notificationsEnabled() && app.prefs.token() != null;
        if (!want) { js.cancel(JOB_ID); return; }
        if (js.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, CatchUpJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60_000L, 5 * 60_000L)
                .setPersisted(true)
                .build();
        try { js.schedule(job); } catch (Exception e) { android.util.Log.w("12Cord", "catch-up job refused: " + e); }
    }

    /** Everything up to now has been seen live (or on screen): later checks start from here. */
    public static void markNow(Context c) {
        App.get(c).prefs.sp().edit().putString(MARK, Snowflake.now()).apply();
    }

    @Override public boolean onStartJob(final JobParameters params) {
        final App app = App.get(this);
        if (!app.loggedIn() || !app.prefs.notificationsEnabled() || app.isForeground()) return false;
        final String mark = app.prefs.sp().getString(MARK, null);
        if (mark == null) { markNow(this); return false; }
        final String upTo = Snowflake.now();
        app.connectIfLoggedIn();
        final long start = System.currentTimeMillis();
        main.post(new Runnable() { @Override public void run() {
            if (app.store.ready) { collect(app, mark, upTo, params); return; }
            if (System.currentTimeMillis() - start > READY_TIMEOUT_MS) { finish(app, null, params, true); return; }
            main.postDelayed(this, 1000);
        }});
        return true;
    }

    private void collect(final App app, final String mark, final String upTo, final JobParameters params) {
        Store store = app.store;
        final List<Channel> todo = new ArrayList<>();
        for (Channel c : store.privates) if (wanted(c, mark)) todo.add(c);
        for (Guild g : store.guilds) {
            if (g.muted) continue;
            for (Channel c : g.channels) if (c.mentionCount > 0 && wanted(c, mark)) todo.add(c);
        }
        Collections.sort(todo, (a, b) -> Snowflake.compare(b.lastMessageId, a.lastMessageId));
        while (todo.size() > MAX_CHANNELS) todo.remove(todo.size() - 1);
        if (todo.isEmpty()) { finish(app, upTo, params, false); return; }
        final int[] left = { todo.size() };
        for (final Channel c : todo) {
            final String after = Snowflake.compare(mark, c.lastReadId) > 0 ? mark : c.lastReadId;
            app.api.get("/channels/" + c.id + "/messages?limit=5", new Api.Callback() {
                @Override public void onResult(String body) {
                    try {
                        JSONArray a = new JSONArray(body);
                        for (int i = a.length() - 1; i >= 0; i--) {
                            Message m = Message.parse(a.getJSONObject(i));
                            if (m.guildId == null && c.guildId != null) m.guildId = c.guildId;
                            if (after == null || Snowflake.compare(m.id, after) > 0) app.notifier.onMessage(m, false);
                        }
                    } catch (Exception ignored) { }
                    done();
                }
                @Override public void onError(ApiException e) { done(); }
                private void done() { if (--left[0] == 0) finish(app, upTo, params, false); }
            });
        }
    }

    private static boolean wanted(Channel c, String mark) {
        if (c.muted || c.lastMessageId == null || !c.isUnread()) return false;
        return Snowflake.compare(c.lastMessageId, mark) > 0;
    }

    private void finish(App app, String upTo, JobParameters params, boolean retry) {
        if (upTo != null) app.prefs.sp().edit().putString(MARK, upTo).apply();
        com.fivecord.widget.Widgets.refresh(app);
        if (!app.isForeground() && !CallService.running()) app.gateway.pause();
        jobFinished(params, retry);
    }

    @Override public boolean onStopJob(JobParameters params) {
        main.removeCallbacksAndMessages(null);
        App app = App.get(this);
        if (!app.isForeground() && !CallService.running()) app.gateway.pause();
        return true;
    }
}
