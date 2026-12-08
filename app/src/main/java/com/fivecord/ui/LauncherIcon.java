package com.fivecord.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.fivecord.R;

/**
 * The app icon styles. Each is an activity-alias of MainActivity with its own icon; picking one
 * enables that alias and disables the others, and the launcher redraws the icon.
 */
public final class LauncherIcon {
    private LauncherIcon() {}

    public static final String[] IDS = { "Classic", "TouchWiz", "Material", "Dark", "Light" };
    public static final String[] LABELS = { "Classic", "TouchWiz", "Material", "Dark", "Light" };
    public static final int[] ICONS = { R.mipmap.ic_launcher, R.mipmap.ic_launcher_touchwiz, R.mipmap.ic_launcher_material,
            R.mipmap.ic_launcher_dark, R.mipmap.ic_launcher_light };

    private static ComponentName cn(Context c, String id) { return new ComponentName(c.getPackageName(), "com.fivecord.Launcher" + id); }

    public static String current(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String id : IDS) {
            int s = pm.getComponentEnabledSetting(cn(c, id));
            boolean on = s == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || (s == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && "Classic".equals(id));
            if (on) return id;
        }
        return "Classic";
    }

    public static void set(Context c, String id) {
        PackageManager pm = c.getPackageManager();
        // turn the new one on first, so there is never a moment with no launcher entry
        pm.setComponentEnabledSetting(cn(c, id), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        for (String other : IDS) {
            if (other.equals(id)) continue;
            pm.setComponentEnabledSetting(cn(c, other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }
}
