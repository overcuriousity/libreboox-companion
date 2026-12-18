package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class FilterListTest {
    private static FilterList of(String listed, String custom, String server) throws Exception {
        String l = listed.isEmpty() ? "[]" : "[\"" + listed.replace(",", "\",\"") + "\"]";
        String c = custom.isEmpty() ? "[]" : "[\"" + custom.replace(",", "\",\"") + "\"]";
        return FilterList.fromServer(new JSONObject("{\"version\":1,\"listed\":" + l + ",\"custom\":" + c + "}"), server);
    }

    @Test public void blocksNameAndSubdomains() throws Exception {
        FilterList f = of("snssdk.com", "", "alexandria.mikoshi.de");
        assertTrue(f.blocks("snssdk.com"));
        assertTrue(f.blocks("ic.snssdk.com"));
        assertFalse(f.blocks("notsnssdk.com"));
        assertFalse(f.blocks("com"));
    }

    @Test public void wildcardMeansSame() throws Exception {
        FilterList f = of("", "*.tracker.net", "alexandria.mikoshi.de");
        assertTrue(f.blocks("tracker.net"));
        assertTrue(f.blocks("a.tracker.net"));
        assertFalse(f.blocks("xtracker.net"));
    }

    @Test public void caseAndTrailingDot() throws Exception {
        FilterList f = of("Ads.Example.COM.", "", "alexandria.mikoshi.de");
        assertTrue(f.blocks("ADS.example.com."));
        assertTrue(f.blocks("x.ads.example.com"));
    }

    @Test public void neverBlocksServerHost() throws Exception {
        FilterList f = of("mikoshi.de,alexandria.mikoshi.de", "*.mikoshi.de,ok.example.com", "alexandria.mikoshi.de");
        assertFalse(f.blocks("alexandria.mikoshi.de"));
        assertFalse(f.blocks("mikoshi.de"));
        assertTrue(f.blocks("ok.example.com"));
        assertEquals(1, f.size());
    }

    @Test public void emptyFetchKeepsCurrent() throws Exception {
        FilterList cur = of("a.com", "", "s.de");
        FilterList empty = of("", "", "s.de");
        assertSame(cur, FilterList.replace(cur, empty));
        FilterList next = of("b.com", "", "s.de");
        assertSame(next, FilterList.replace(cur, next));
        assertSame(empty, FilterList.replace(empty, empty));
    }

    @Test public void roundTripsJson() throws Exception {
        FilterList f = of("a.com,b.com", "*.c.net", "s.de");
        FilterList g = FilterList.fromJson(f.toJson());
        assertEquals(f.listed(), g.listed());
        assertEquals(f.custom(), g.custom());
        assertTrue(g.blocks("x.c.net"));
        assertEquals(3, g.size());
    }

    @Test public void fromPublicListIgnoresComments() {
        FilterList f = FilterList.fromPublicList("# hi\n\nA.com\n  b.com.  \nnot a host\nmikoshi.de\n", "alexandria.mikoshi.de");
        assertEquals(java.util.Arrays.asList("a.com", "b.com"), f.listed());
        assertTrue(f.custom().isEmpty());
    }
}
