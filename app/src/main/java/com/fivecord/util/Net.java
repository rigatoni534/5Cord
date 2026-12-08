package com.fivecord.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import com.fivecord.App;

/** Network type checks for the data saver and GIF autoplay settings. */
public final class Net {
    private Net() {}

    /** True on mobile data (or any connection the system calls metered). */
    public static boolean metered(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null) return false;
            return cm.isActiveNetworkMetered();
        } catch (Exception e) {
            return false;
        }
    }

    /** Should GIFs / animated stickers play by themselves right now? */
    public static boolean animate(Context c) {
        int m = App.get(c).prefs.gifMode();
        if (m == 2) return false;
        if (m == 1 && metered(c)) return false;
        return !(App.get(c).prefs.dataSaver() && metered(c));
    }

    /** Should pictures load without a tap right now? */
    public static boolean autoLoadImages(Context c) {
        App app = App.get(c);
        if (!app.prefs.compactImages()) return false;
        return !(app.prefs.dataSaver() && metered(c));
    }
}
