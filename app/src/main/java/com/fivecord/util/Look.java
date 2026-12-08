package com.fivecord.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * Look & feel settings applied to every screen: AMOLED black (the "night" resource variant
 * holds the black colours) and the text size (a font scale on top of the system one).
 * Activities call {@link #wrap} from attachBaseContext.
 */
public final class Look {
    private Look() {}

    public static Context wrap(Context base) {
        SharedPreferences sp = base.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        boolean black = sp.getBoolean("amoled", false);
        int scale = sp.getInt("text_scale", 100);
        if (!black && scale == 100) return base;
        Configuration c = new Configuration(base.getResources().getConfiguration());
        if (black) c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        if (scale != 100) c.fontScale = c.fontScale * scale / 100f;
        return base.createConfigurationContext(c);
    }
}
