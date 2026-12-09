package com.fivecord.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public class DocsTest {
    private static String file(String name) throws Exception {
        File f = new File("../" + name);
        if (!f.exists()) f = new File(name);
        return Docs.stripComments(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void roadmapPercent() throws Exception {
        Docs.Roadmap r = Docs.roadmap(file("ROADMAP.md"));
        assertTrue(r.areas.size() >= 8);
        int p = r.percent();
        assertTrue("percent " + p, p > 0 && p < 100);
        assertEquals("Not planned", r.areas.get(r.areas.size() - 1).name);
        assertEquals(-1, r.areas.get(r.areas.size() - 1).percent());
        System.out.println("Roadmap: " + p + "% (" + r.count(Docs.DONE) + " done, " + r.count(Docs.PARTLY) + " partly, "
                + r.count(Docs.PLANNED) + " planned)");
    }

    @Test public void changelogNewestFirst() throws Exception {
        List<Docs.Release> c = Docs.changelog(file("CHANGELOG.md"));
        assertTrue(c.size() >= 8);
        assertTrue(c.get(0).body.startsWith("*"));  // date line, then the list
        String v = new java.util.Scanner(new File(new File("../version.properties").exists() ? "../version.properties" : "version.properties"))
                .useDelimiter("\\Z").next().replaceAll("(?s).*VERSION_NAME=([^\\s]+).*", "$1");
        assertEquals("the changelog's newest entry matches version.properties", v, c.get(0).version);
    }
}
