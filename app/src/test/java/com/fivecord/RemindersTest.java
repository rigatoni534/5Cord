package com.fivecord;

import org.junit.Test;

import java.util.Calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RemindersTest {
    private static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, mo, d, h, mi);
        return c.getTimeInMillis();
    }

    @Test public void relativeChoices() {
        long now = at(2026, Calendar.DECEMBER, 9, 22, 15);
        assertEquals(now + 30 * 60_000L, Reminders.dueFor("In 30 minutes", now));
        assertEquals(now + 3600_000L, Reminders.dueFor("In 1 hour", now));
        assertEquals(now + 3 * 3600_000L, Reminders.dueFor("In 3 hours", now));
    }

    @Test public void tomorrowAndNextWeekAreAtNine() {
        long now = at(2026, Calendar.DECEMBER, 9, 22, 15); // a Wednesday
        assertEquals(at(2026, Calendar.DECEMBER, 10, 9, 0), Reminders.dueFor("Tomorrow", now));
        assertEquals(at(2026, Calendar.DECEMBER, 14, 9, 0), Reminders.dueFor("Next week", now)); // Monday
        long monday = at(2026, Calendar.DECEMBER, 14, 8, 0);
        assertEquals(at(2026, Calendar.DECEMBER, 21, 9, 0), Reminders.dueFor("Next week", monday));
    }

    @Test public void isoIsUtc() {
        String s = Reminders.iso(0);
        assertTrue(s, s.startsWith("1970-01-01T00:00:00.000"));
    }
}
