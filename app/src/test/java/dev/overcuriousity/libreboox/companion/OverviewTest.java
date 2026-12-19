package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class OverviewTest {
    private static JSONObject line(String state, String item, String result, String group) throws Exception {
        JSONObject l = new JSONObject().put("state", state).put("item", item).put("result", result).put("text", item + ": " + result);
        if (group != null) l.put("group", group);
        return l;
    }

    private static JSONObject response(String verdict, JSONObject... lines) throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray().put(new JSONObject().put("id", "r").put("lines", new JSONArray(Arrays.asList(lines)))))
            .put("notMeasured", new JSONArray().put("59.41.197.202").put("119.23.143.188"));
        if (verdict != null) r.put("verdict", verdict);
        return r;
    }

    private static List<String> hosts(List<Overview.Entry> entries) {
        List<String> out = new ArrayList<>();
        for (Overview.Entry e : entries) out.add(e.host());
        return out;
    }

    @Test public void verdictOkWhenNoProblems() throws Exception {
        Overview o = Overview.from(response("ok", line("ok", "a.boox.com", "DNS → 0.0.0.0", "blocked")), FilterState.Kind.ON, 5);
        assertTrue(o.allGood());
        assertTrue(o.problems().isEmpty());
    }

    @Test public void problemsNamedHostAndResult() throws Exception {
        Overview o = Overview.from(response("problems", line("warn", "index1.boox.com", "open (47.88.4.191)", "problem")), FilterState.Kind.ON, 5);
        assertFalse(o.allGood());
        assertEquals(List.of("index1.boox.com reachable (47.88.4.191)"), o.problems());
        assertTrue(o.sections().get(Overview.Group.BLOCKED).isEmpty());
    }

    @Test public void filterOffIsAProblem() throws Exception {
        JSONObject ok = response("ok");
        for (FilterState.Kind k : new FilterState.Kind[] {FilterState.Kind.OFF, FilterState.Kind.NOT_ALLOWED, FilterState.Kind.NO_LIST}) {
            Overview o = Overview.from(ok, k, 5);
            assertFalse(k.toString(), o.allGood());
            assertEquals(1, o.problems().size());
            assertTrue(o.problems().get(0), o.problems().get(0).contains("listed hosts may be reachable"));
        }
        assertEquals("BOOX filter is off — listed hosts may be reachable", Overview.from(ok, FilterState.Kind.OFF, 5).problems().get(0));
    }

    @Test public void pausedIsNotAProblem() throws Exception {
        assertTrue(Overview.from(response("ok"), FilterState.Kind.PAUSED_OTHER_VPN, 5).allGood());
        assertTrue(Overview.from(response("ok"), FilterState.Kind.STARTING, 5).allGood());
    }

    @Test public void sectionsCountedAndOrdered() throws Exception {
        Overview o = Overview.from(response("ok",
            line("ok", "a.boox.com", "DNS → 0.0.0.0", "blocked"),
            line("ok", "b.boox.com", "DNS → 0.0.0.0", "blocked"),
            line("ok", "onyxHostBaseUrl", "libreboox", "libreboox"),
            line("ok", "ads.example.com", "DNS → 0.0.0.0", "custom"),
            line("info", "data.boox.com", "open (1.2.3.4)", "not_filtered"),
            line("info", "private_dns_mode", "off", "info")), FilterState.Kind.ON, 5);
        assertEquals(List.of(Overview.Group.BLOCKED, Overview.Group.LIBREBOOX, Overview.Group.CUSTOM, Overview.Group.NOT_FILTERED),
            new ArrayList<>(o.sections().keySet()));
        assertEquals(List.of("a.boox.com", "b.boox.com"), hosts(o.sections().get(Overview.Group.BLOCKED)));
        assertEquals("DNS → 0.0.0.0", o.sections().get(Overview.Group.BLOCKED).get(0).result());
        assertEquals(1, o.sections().get(Overview.Group.LIBREBOOX).size());
        assertEquals(1, o.sections().get(Overview.Group.CUSTOM).size());
        assertEquals(1 + 2, o.sections().get(Overview.Group.NOT_FILTERED).size());
    }

    @Test public void notMeasuredIpsInNotFiltered() throws Exception {
        Overview o = Overview.from(response("ok"), FilterState.Kind.ON, 5);
        List<Overview.Entry> nf = o.sections().get(Overview.Group.NOT_FILTERED);
        assertEquals(List.of("59.41.197.202", "119.23.143.188"), hosts(nf));
        assertEquals("not measurable by DNS", nf.get(0).result());
    }

    @Test public void everyNotFilteredHostSaysWhy() throws Exception {
        JSONObject withWhy = line("info", "data.boox.com", "open (1.2.3.4)", "not_filtered").put("why", "Covered by the cluster entry.");
        JSONObject sameRow = line("info", "eur.boox.com", "open (1.2.3.5)", "not_filtered").put("why", "Covered by the cluster entry.");
        JSONObject blocked = line("ok", "a.boox.com", "DNS → 0.0.0.0", "blocked");
        JSONObject older = line("info", "ntp1.boox.com", "open (1.2.3.6)", "not_filtered");
        JSONObject r = new JSONObject().put("rows", new JSONArray()
                .put(new JSONObject().put("id", "main").put("how", "Main how.").put("lines", new JSONArray().put(withWhy).put(sameRow).put(blocked)))
                .put(new JSONObject().put("id", "ntp").put("how", "Accepted: the launcher writes it.").put("lines", new JSONArray().put(older))))
            .put("notMeasured", new JSONArray().put("59.41.197.202"));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        List<Overview.Entry> nf = o.sections().get(Overview.Group.NOT_FILTERED);
        assertEquals(List.of("data.boox.com", "eur.boox.com", "ntp1.boox.com", "59.41.197.202"), hosts(nf));
        // each host carries its own reason, even when hosts share a row
        assertEquals("Covered by the cluster entry.", nf.get(0).why());
        assertEquals("Covered by the cluster entry.", nf.get(1).why());
        // an older libreboox sends no why: the row's how stands in
        assertEquals("Accepted: the launcher writes it.", nf.get(2).why());
        // the built-in addresses get the companion's own reason
        assertEquals(Overview.NOT_MEASURABLE_WHY, nf.get(3).why());
        assertEquals("", o.sections().get(Overview.Group.BLOCKED).get(0).why());
    }

    private static JSONObject oldLine(String state, String item, String via, String result) throws Exception {
        // An older libreboox (before `group`): state, item, via, expected, result, text.
        return new JSONObject().put("state", state).put("item", item).put("via", via).put("expected", "—")
            .put("result", result).put("text", item + ": " + result);
    }

    @Test public void oldServerWithoutGroupsStillShows() throws Exception {
        Overview o = Overview.from(response(null,
            oldLine("warn", "index1.boox.com", "block list", "open (47.88.4.191)"),
            oldLine("fail", "private_dns_mode", "Android setting", "hostname"),
            oldLine("ok", "a.boox.com", "block list", "DNS → 0.0.0.0"),
            oldLine("ok", "b.boox.com", "block list", "DNS → libreboox"),
            oldLine("ok", "clusterHost.onyxHostBaseUrl", "cluster entry", "libreboox"),
            oldLine("info", "c.example.com", "not listed", "open (1.2.3.4)"),
            oldLine("info", "d.boox.com", "block list", "not measured"),
            oldLine("info", "private_dns_specifier", "Android setting", "unset"),
            oldLine("info", "e.example.com", "", "open")), FilterState.Kind.ON, 5);
        assertEquals(2, o.problems().size());
        assertEquals("index1.boox.com reachable (47.88.4.191)", o.problems().get(0));
        assertFalse(o.allGood());
        assertEquals(List.of("a.boox.com"), hosts(o.sections().get(Overview.Group.BLOCKED)));
        assertEquals(List.of("b.boox.com", "clusterHost.onyxHostBaseUrl"), hosts(o.sections().get(Overview.Group.LIBREBOOX)));
        // not listed lines, then the server's notMeasured addresses; unmeasured and settings lines are info (hidden)
        assertEquals(List.of("c.example.com", "59.41.197.202", "119.23.143.188"), hosts(o.sections().get(Overview.Group.NOT_FILTERED)));
        assertTrue(o.sections().get(Overview.Group.CUSTOM).isEmpty());
        // no rows and no notMeasured at all: no crash
        assertTrue(Overview.from(new JSONObject(), FilterState.Kind.ON, 5).allGood());
    }

    @Test public void pageClampsToTheLastPage() {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < 45; i++) l.add(i);
        assertEquals(20, Overview.page(l, 0, 20).size());
        assertEquals(5, Overview.page(l, 2, 20).size());
        assertEquals(5, Overview.page(l, 7, 20).size());
        assertEquals(2, Overview.lastPage(45, 20));
        assertEquals(0, Overview.lastPage(0, 20));
        assertTrue(Overview.page(new ArrayList<Integer>(), 3, 20).isEmpty());
        assertEquals(20, Overview.page(l, -1, 20).size());
    }
}
