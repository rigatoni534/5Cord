package com.fivecord.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdaterTest {
    @Test public void versionCompare() {
        assertTrue(Updater.compare("1.0.1", "1.0.0") > 0);
        assertTrue(Updater.compare("1.10.0", "1.9.9") > 0);
        assertTrue(Updater.compare("1.0", "1.0.0") == 0);
        assertTrue(Updater.compare("0.9.0", "1.0.0") < 0);
        assertTrue(Updater.compare("2.0.0-beta", "1.9.0") > 0);
    }
}
