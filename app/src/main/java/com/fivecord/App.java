package com.fivecord;

import android.app.Activity;
import com.fivecord.model.User;
import java.util.List;
import java.util.ArrayList;
import org.json.JSONObject;
import org.json.JSONArray;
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
    public com.fivecord.util.anim.AnimLoader anim;
    public Notifier notifier;
    public OfflineCache offline;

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
        anim = new com.fivecord.util.anim.AnimLoader(this);
        notifier = new Notifier(this);
        offline = new OfflineCache(this);
        Reminders.rescheduleAll(this);
        api.setToken(prefs.token());
        api.setUnauthorizedListener(new Api.UnauthorizedListener() {
            @Override public void onUnauthorized() {
                main.post(new Runnable() { @Override public void run() { onTokenInvalid(); } });
            }
        });
        gateway = new Gateway(this, store, new Gateway.Events() {
            @Override public void onAuthFailed() { onTokenInvalid(); }
            @Override public void onMessage(Message m) { notifier.onMessage(m, started > 0); }
            @Override public void onReadyForCache(String userId, org.json.JSONObject trimmed) {
                offline.saveReady(userId, trimmed);
                final User u = User.parse(trimmed.optJSONObject("user"));
                final String tok = prefs.token();
                if (u != null && tok != null) main.post(new Runnable() { @Override public void run() { rememberAccount(u, tok); } });
            }
        });
        loadOfflineState();

        gateway.setUseIntents(prefs.useIntents());
        showOverflowButton();
        com.fivecord.util.Palette.load(this);

        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) {
                if (started++ == 0) onForeground();
            }
            @Override public void onActivityStopped(Activity a) {
                if (--started == 0) onBackground();
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {
                if (a instanceof com.fivecord.ui.kit.TwelveActivity) return; // Compose screens style themselves
                com.fivecord.util.ThemeChrome.onCreated(a);
                com.fivecord.ui.MenuKeys.install(a); // 5Cord's own ⋮ menu; Menu key: once = menu, twice = search
            }
            @Override public void onActivityPostCreated(Activity a, Bundle b) {
                if (a instanceof com.fivecord.ui.kit.TwelveActivity) return;
                com.fivecord.util.ThemeChrome.edgeToEdge(a); // Android 15+ draws every window edge to edge
            }
            @Override public void onActivityResumed(Activity a) {
                if (a instanceof com.fivecord.ui.kit.TwelveActivity) return;
                com.fivecord.util.ThemeChrome.onResumed(a);
                com.fivecord.ui.CallBanner.update(a);   // "In call with …" strip while a call runs
            }
            @Override public void onActivityPaused(Activity a) {
                com.fivecord.ui.CallBanner.paused(a);
            }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });

        // network up/down (the modern callback: CONNECTIVITY_ACTION is deprecated)
        ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(
                new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(android.net.Network n) { main.post(new Runnable() { @Override public void run() { gateway.onNetworkChanged(true); } }); }
                    @Override public void onLost(android.net.Network n) { main.post(new Runnable() { @Override public void run() { gateway.onNetworkChanged(isNetworkUp()); } }); }
                });
    }

    /**
     * Phones with a hardware Menu key (the Galaxy S4's left key) hide the action bar's ⋮ button,
     * so its menus are easy to miss. Tell the framework there is no Menu key so ⋮ always shows;
     * the key keeps working too. ViewConfiguration objects are shared per density, so this covers
     * every screen. Harmless if the field isn't there (newer Android has no such keys anyway).
     */
    private void showOverflowButton() {
        try {
            android.view.ViewConfiguration cfg = android.view.ViewConfiguration.get(this);
            java.lang.reflect.Field f = android.view.ViewConfiguration.class.getDeclaredField("sHasPermanentMenuKey");
            f.setAccessible(true);
            f.setBoolean(cfg, false);
        } catch (Throwable ignored) {}
    }

    public boolean isNetworkUp() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    public boolean isForeground() { return started > 0; }

    public boolean loggedIn() { return prefs.token() != null; }

    private final Runnable pauseRunnable = new Runnable() { @Override public void run() {
        if (started == 0 && !serviceRunning && !com.fivecord.service.CallService.running()) gateway.pause();
    }};

    private void onForeground() {
        main.removeCallbacks(pauseRunnable);
        connectIfLoggedIn();
    }

    private void onBackground() {
        if (!serviceRunning && !com.fivecord.service.CallService.running()) main.postDelayed(pauseRunnable, BACKGROUND_DISCONNECT_MS);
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
            // Android 12+: a foreground service can only start while 12Cord is in front.
            try { startForegroundService(i); } catch (Exception e) { android.util.Log.w("12Cord", "service start refused: " + e); }
        } else if (!want && serviceRunning) {
            stopService(i);
            if (started == 0) main.postDelayed(pauseRunnable, BACKGROUND_DISCONNECT_MS);
        }
    }

    public void setServiceRunning(boolean running) { serviceRunning = running; }

    /** Log in (or add and switch to) an account. me is the user from GET /users/@me, if known. */
    public void login(String token, User me) {
        if (com.fivecord.voice.Calls.get().active()) com.fivecord.voice.Calls.get().hangUp();
        gateway.disconnect();
        notifier.cancelAll();
        prefs.setToken(token);
        api.setToken(token);
        store.clear();
        if (me != null) rememberAccount(me, token);
        loadOfflineState();
        connectIfLoggedIn();
    }

    public void login(String token) { login(token, null); }

    /**
     * Discord handed out a new token for this account (after a password or two-factor change,
     * the old one stops working): keep everything, just use and save the new one and reconnect.
     */
    public void replaceToken(String token) {
        if (token == null || token.isEmpty() || token.equals(prefs.token())) return;
        String old = prefs.token();
        prefs.setToken(token);
        api.setToken(token);
        JSONArray out = new JSONArray();
        for (JSONObject a : accounts()) {
            if (old != null && old.equals(a.optString("token"))) {
                try { a.put("token", token); } catch (Exception ignored) {}
            }
            out.put(a);
        }
        prefs.setAccounts(out);
        gateway.disconnect();
        connectIfLoggedIn();
    }

    // ---- accounts -------------------------------------------------------------------

    /** Saved accounts, current one first is not guaranteed: order of adding. */
    public List<JSONObject> accounts() {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = prefs.accounts();
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) out.add(a.optJSONObject(i));
        return out;
    }

    /** Id of the account in use (known before READY from the saved list), or null. */
    public String accountId() {
        if (store.me != null) return store.me.id;
        String t = prefs.token();
        for (JSONObject a : accounts()) if (t != null && t.equals(a.optString("token"))) return a.optString("id", null);
        return null;
    }

    /** Add or refresh an account in the saved list. */
    public void rememberAccount(User u, String token) {
        JSONArray out = new JSONArray();
        boolean found = false;
        for (JSONObject a : accounts()) {
            if (u.id.equals(a.optString("id"))) { out.put(accountJson(u, token)); found = true; }
            else if (!token.equals(a.optString("token"))) out.put(a);
        }
        if (!found) out.put(accountJson(u, token));
        prefs.setAccounts(out);
    }

    private static JSONObject accountJson(User u, String token) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", u.id).put("username", u.username).put("token", token);
            if (u.globalName != null) o.put("global_name", u.globalName);
            if (u.avatar != null) o.put("avatar", u.avatar);
        } catch (Exception ignored) {}
        return o;
    }

    public void switchAccount(String token) {
        if (token == null || token.equals(prefs.token())) return;
        prefs.setLastGuild(null);
        login(token, null);
    }

    /**
     * Log out of the current account: forget its token and saved data. If other accounts
     * are saved, switch to the next one and return true; otherwise wipe everything.
     */
    public boolean logout() {
        String id = accountId();
        String tok = prefs.token();
        JSONArray rest = new JSONArray();
        for (JSONObject a : accounts()) {
            if (a.optString("id").equals(id) || a.optString("token").equals(tok)) continue;
            rest.put(a);
        }
        if (rest.length() > 0) {
            prefs.setAccounts(rest);
            offline.delete(id);
            prefs.setLastGuild(null);
            login(rest.optJSONObject(0).optString("token"), null);
            return true;
        }
        wipeAll();
        return false;
    }

    // ---- offline state ----------------------------------------------------------------

    /** Show the last saved servers/DMs right away; the live READY replaces them. */
    private void loadOfflineState() {
        final String id = accountId();
        if (id == null || prefs.token() == null) return;
        final String tok = prefs.token();
        new Thread(new Runnable() { @Override public void run() {
            String json = offline.loadReady(id);
            if (json == null) return;
            final Store.ReadyData r;
            try { r = Gateway.parseReady(new org.json.JSONObject(json)); } catch (Exception e) { return; }
            main.post(new Runnable() { @Override public void run() {
                if (!store.ready && tok.equals(prefs.token()) && !gatewayDisabledForTests) store.applyCached(r);
            }});
        }}, "offline-load").start();
    }

    /** Wipe tokens of every account and every bit of cached data. */
    private void wipeAll() {
        if (com.fivecord.voice.Calls.get().active()) com.fivecord.voice.Calls.get().hangUp();
        gateway.disconnect();
        stopService(new Intent(this, GatewayService.class));
        prefs.clearAll();
        api.setToken(null);
        store.clear();
        images.clear();
        anim.clear();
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
        String who = store.me != null ? store.me.username : "An account";
        if (logout()) {
            android.widget.Toast.makeText(this, who + " was logged out by Discord. Switched to your next account.", android.widget.Toast.LENGTH_LONG).show();
            Intent i = new Intent(this, com.fivecord.ui.MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            return;
        }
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
