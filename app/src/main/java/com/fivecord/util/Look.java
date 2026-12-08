package com.fivecord.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * The text size setting (a font scale on top of the system one), applied to every screen.
 * Activities call {@link #wrap} from attachBaseContext. Colors and themes live in {@link Palette}.
 */
public final class Look {
    private Look() {}

    public static Context wrap(Context base) {
        SharedPreferences sp = base.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        int scale = sp.getInt("text_scale", 100);
        if (scale == 100) return base;
        Configuration c = new Configuration(base.getResources().getConfiguration());
        c.fontScale = c.fontScale * scale / 100f;
        return base.createConfigurationContext(c);
    }
}
