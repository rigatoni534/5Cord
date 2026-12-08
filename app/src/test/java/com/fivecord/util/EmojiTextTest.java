package com.fivecord.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fivecord.model.Emoji;

import org.junit.Test;

public class EmojiTextTest {
    @Test public void jumboOnlyForEmojiOnlyMessages() {
        assertTrue(Markdown.onlyEmoji("😀"));                       // 😀
        assertTrue(Markdown.onlyEmoji("😀 ❤️"));          // 😀 ❤️
        assertTrue(Markdown.onlyEmoji("<:pepe:123456789012345678>"));
        assertTrue(Markdown.onlyEmoji("<a:dance:123456789012345678> 👍🏽")); // 👍🏽
        assertTrue(Markdown.onlyEmoji("👨‍👩‍👧"));     // family ZWJ
        assertFalse(Markdown.onlyEmoji("hi 😀"));
        assertFalse(Markdown.onlyEmoji("123"));
        assertFalse(Markdown.onlyEmoji(""));
        assertFalse(Markdown.onlyEmoji("   "));
    }

    @Test public void reactionKeys() {
        assertEquals("%F0%9F%91%8D", Emoji.unicode("👍").reactionKey());
        assertEquals("pepe%3A123456789012345678", Emoji.custom("123456789012345678", "pepe", false).reactionKey());
        assertEquals("<a:dance:1>", Emoji.custom("1", "dance", true).toMessage());
        assertEquals("<:pepe:2>", Emoji.custom("2", "pepe", false).toMessage());
    }

    @Test public void isoTimestamps() {
        assertEquals(1700000000000L, TimeFmt.parseIso("2023-11-14T22:13:20.000000+00:00"));
        assertEquals(1700000000000L, TimeFmt.parseIso("2023-11-14T23:13:20+01:00"));
        assertEquals(1700000000000L, TimeFmt.parseIso("2023-11-14T22:13:20.123Z") - 0); // Z: fraction dropped
        assertEquals(0L, TimeFmt.parseIso("garbage"));
    }
}
