package com.fivecord.util;

import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Overwrite;
import com.fivecord.model.Role;

import java.math.BigInteger;
import java.util.List;

/** Discord permission computation (base guild perms + channel overwrites). */
public final class Perms {
    public static final long ADMINISTRATOR = 1L << 3;
    public static final long VIEW_CHANNEL = 1L << 10;
    public static final long SEND_MESSAGES = 1L << 11;
    public static final long MANAGE_MESSAGES = 1L << 13;
    public static final long MANAGE_CHANNELS = 1L << 4;
    public static final long ATTACH_FILES = 1L << 15;
    public static final long READ_MESSAGE_HISTORY = 1L << 16;
    public static final long ADD_REACTIONS = 1L << 6;
    public static final long MANAGE_THREADS = 1L << 34;
    public static final long SEND_MESSAGES_IN_THREADS = 1L << 38;
    public static final long CHANGE_NICKNAME = 1L << 26;
    public static final long MENTION_EVERYONE = 1L << 17;
    public static final long PIN_MESSAGES = 1L << 51;
    public static final long ALL = -1L;

    private Perms() {}

    public static long parse(String s) {
        if (s == null || s.length() == 0) return 0;
        try { return Long.parseLong(s); } catch (NumberFormatException e) {
            try { return new BigInteger(s).longValue(); } catch (Exception e2) { return 0; }
        }
    }

    public static long base(Guild g, String myId) {
        if (myId != null && myId.equals(g.ownerId)) return ALL;
        Role everyone = g.roles.get(g.id);
        long p = everyone != null ? everyone.permissions : 0;
        List<String> mine = g.myRoles;
        if (mine != null) for (String rid : mine) {
            Role r = g.roles.get(rid);
            if (r != null) p |= r.permissions;
        }
        if ((p & ADMINISTRATOR) != 0) return ALL;
        return p;
    }

    public static long channel(Guild g, Channel c, String myId, long base) {
        if (base == ALL) return ALL;
        long p = base;
        Overwrite everyone = null, member = null;
        long allow = 0, deny = 0;
        List<String> mine = g.myRoles;
        for (Overwrite w : c.overwrites) {
            if (w.type == 0 && w.id.equals(g.id)) everyone = w;
            else if (w.type == 1 && w.id.equals(myId)) member = w;
            else if (w.type == 0 && mine != null && mine.contains(w.id)) { allow |= w.allow; deny |= w.deny; }
        }
        if (everyone != null) { p &= ~everyone.deny; p |= everyone.allow; }
        p &= ~deny;
        p |= allow;
        if (member != null) { p &= ~member.deny; p |= member.allow; }
        return p;
    }

    public static boolean has(long perms, long bit) { return perms == ALL || (perms & bit) == bit; }
}
