package com.fivecord.ui;

import com.fivecord.R;
import com.fivecord.model.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 5Cord's own badges: only people using 5Cord see them, next to Discord's badges on profiles. */
public final class ClientBadges {
    private ClientBadges() {}

    public static final class Badge {
        public final String name;
        public final int icon;
        Badge(String name, int icon) { this.name = name; this.icon = icon; }
    }

    public static List<Badge> of(User u) {
        List<Badge> out = new ArrayList<>();
        if (u == null || u.username == null) return out;
        String name = u.username.toLowerCase(Locale.ROOT);
        if (name.equals("ri.gatoni")) out.add(new Badge("12Cord Creator", R.mipmap.ic_launcher));
        return out;
    }
}
