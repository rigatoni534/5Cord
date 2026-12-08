package com.fivecord;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.Gateway;
import com.fivecord.net.Http;
import com.fivecord.service.GatewayService;
import com.fivecord.service.Notifier;
import com.fivecord.ui.LoginActivity;
import com.fivecord.util.ImageLoader;

import java.io.File;

public final class App extends Application {
    private static App instance;

    public Prefs prefs;
    public Store store;
    public Api api;
    public Gateway gateway;
    public ImageLoader images;
    public Notifier notifier;

    private final Handler main = new Handler(Looper.getMainLooper());
    private int started;
    private boolean serviceRunning;
    private static final long BACKGROUND_DISCONNECT_MS = 60_000;

    public static App get() { return instance; }
    public static App get(Context c) { return (App) c.getApplicationContext(); }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        store = new Store();
        api = new Api(this);
        images = new ImageLoader(this);
        notifier = new Notifier(this);
        api.setToken(prefs.token());
        api.setUnauthorizedListener(new Api.UnauthorizedListener() {
            @Override public void onUnauthorized() {
                main.post(new Runnable() { @Override public void run() { onTokenInvalid(); } });
            }
        });
        gateway = new Gateway(this, store, new Gateway.Events() {
            @Override public void onAuthFailed() { onTokenInvalid(); }
            @Override public void onMessage(Message m) { notifier.onMessage(m, started > 0); }
        });

        gateway.setUseIntents(prefs.useIntents());

        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) {
                if (started++ == 0) onForeground();
            }
            @Override public void onActivityStopped(Activity a) {
                if (--started == 0) onBackground();
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });

        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                gateway.onNetworkChanged(isNetworkUp());
            }
        }, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    public boolean isNetworkUp() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    public boolean isForeground() { return started > 0; }

    public boolean loggedIn() { return prefs.token() != null; }

    private final Runnable pauseRunnable = new Runnable() { @Override public void run() {
        if (started == 0 && !serviceRunning) gateway.pause();
    }};

    private void onForeground() {
        main.removeCallbacks(pauseRunnable);
        connectIfLoggedIn();
    }

    private void onBackground() {
        if (!serviceRunning) main.postDelayed(pauseRunnable, BACKGROUND_DISCONNECT_MS);
    }

    /** Instrumentation tests drive the Store directly; no gateway. */
    public static volatile boolean gatewayDisabledForTests;

    public void connectIfLoggedIn() {
        String t = prefs.token();
        if (t == null || gatewayDisabledForTests) return;
        api.setToken(t);
        gateway.connect(t);
        syncService();
    }

    /** Start/stop the keep-alive service according to the user's setting. */
    public void syncService() {
        boolean want = prefs.notificationsEnabled() && prefs.token() != null;
        Intent i = new Intent(this, GatewayService.class);
        if (want && !serviceRunning) {
            startService(i);
        } else if (!want && serviceRunning) {
            stopService(i);
            if (started == 0) main.postDelayed(pauseRunnable, BACKGROUND_DISCONNECT_MS);
        }
    }

    public void setServiceRunning(boolean running) { serviceRunning = running; }

    public void login(String token) {
        prefs.setToken(token);
        api.setToken(token);
        store.clear();
        connectIfLoggedIn();
    }

    /** Wipe token and every bit of cached data. */
    public void logout() {
        gateway.disconnect();
        stopService(new Intent(this, GatewayService.class));
        prefs.clearAll();
        api.setToken(null);
        store.clear();
        images.clear();
        notifier.cancelAll();
        new Thread(new Runnable() { @Override public void run() {
            Http.clearCache();
            File[] top = getCacheDir().listFiles();
            if (top != null) for (File f : top) {
                if (f.getName().equals("http")) continue; // already evicted; OkHttp keeps its journal open
                if (f.isDirectory()) deleteContents(f);
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            File ext = getExternalCacheDir();
            if (ext != null) deleteContents(ext);
        }}, "wipe").start();
    }

    private void onTokenInvalid() {
        if (prefs.token() == null) return;
        logout();
        Intent i = new Intent(this, LoginActivity.class);
        i.putExtra(LoginActivity.EXTRA_REASON, "Your token was rejected by Discord (expired, changed password, or logged out). Please paste a new one.");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
    }

    private static void deleteContents(File dir) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) deleteContents(f);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
