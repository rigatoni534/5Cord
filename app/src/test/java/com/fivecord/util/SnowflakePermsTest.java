package com.fivecord.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Overwrite;
import com.fivecord.model.Role;

import org.junit.Test;

import java.util.Arrays;

public class SnowflakePermsTest {
    @Test public void snowflakeCompare() {
        assertTrue(Snowflake.compare("999999999999999999", "1000000000000000000") < 0);
        assertTrue(Snowflake.compare("1000000000000000001", "1000000000000000000") > 0);
        assertEquals(0, Snowflake.compare("5", "5"));
        assertTrue(Snowflake.compare(null, "1") < 0);
        // 175928847299117063 is the example id from Discord's docs: 2016-04-30T11:18:25.796Z
        assertEquals(1462015105796L, Snowflake.time("175928847299117063"));
    }

    private static Guild guild() {
        Guild g = new Guild();
        g.id = "100000000000000000";
        g.ownerId = "1";
        Role everyone = new Role();
        everyone.id = g.id;
        everyone.permissions = Perms.VIEW_CHANNEL | Perms.SEND_MESSAGES;
        g.roles.put(everyone.id, everyone);
        Role mod = new Role();
        mod.id = "200000000000000000";
        mod.permissions = 0;
        g.roles.put(mod.id, mod);
        return g;
    }

    @Test public void hiddenChannel() {
        Guild g = guild();
        g.myRoles = Arrays.asList();
        Channel c = new Channel();
        c.id = "300000000000000000";
        Overwrite deny = new Overwrite();
        deny.id = g.id; deny.type = 0; deny.deny = Perms.VIEW_CHANNEL;
        c.overwrites.add(deny);
        long p = Perms.channel(g, c, "42", Perms.base(g, "42"));
        assertFalse(Perms.has(p, Perms.VIEW_CHANNEL));

        // role overwrite re-allows it
        Overwrite allow = new Overwrite();
        allow.id = "200000000000000000"; allow.type = 0; allow.allow = Perms.VIEW_CHANNEL;
        c.overwrites.add(allow);
        g.myRoles = Arrays.asList("200000000000000000");
        p = Perms.channel(g, c, "42", Perms.base(g, "42"));
        assertTrue(Perms.has(p, Perms.VIEW_CHANNEL));

        // member overwrite wins over role
        Overwrite me = new Overwrite();
        me.id = "42"; me.type = 1; me.deny = Perms.VIEW_CHANNEL;
        c.overwrites.add(me);
        p = Perms.channel(g, c, "42", Perms.base(g, "42"));
        assertFalse(Perms.has(p, Perms.VIEW_CHANNEL));

        // owner sees everything
        assertTrue(Perms.has(Perms.channel(g, c, "1", Perms.base(g, "1")), Perms.VIEW_CHANNEL));
    }

    @Test public void bigPermissionStrings() {
        assertEquals(1L << 50 | 1L << 10, Perms.parse(String.valueOf(1L << 50 | 1L << 10)));
        assertEquals(0, Perms.parse(""));
    }
}
