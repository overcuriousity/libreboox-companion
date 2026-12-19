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
        assertEquals(List.of(Overview.Group.BLOCKED, Overview.Group.CUSTOM), new ArrayList<>(o.sections().keySet()));
        assertEquals(List.of("a.boox.com", "b.boox.com"), hosts(o.sections().get(Overview.Group.BLOCKED)));
        assertEquals("DNS → 0.0.0.0", o.sections().get(Overview.Group.BLOCKED).get(0).result());
        assertEquals(1, o.services().size());
        assertEquals(1, o.sections().get(Overview.Group.CUSTOM).size());
        assertEquals(2, o.count(Overview.Group.BLOCKED));
        assertEquals(1, o.count(Overview.Group.LIBREBOOX));
        assertEquals(1, o.count(Overview.Group.CUSTOM));
        // hosts, not reasons: data.boox.com and the two built-in addresses
        assertEquals(1 + 2, o.count(Overview.Group.NOT_FILTERED));
    }

    @Test public void notMeasuredIpsInNotFiltered() throws Exception {
        Overview o = Overview.from(response("ok"), FilterState.Kind.ON, 5);
        assertEquals(List.of(new Overview.Accepted(Overview.NOT_MEASURABLE_WHY, List.of("59.41.197.202", "119.23.143.188"))), o.accepted());
    }

    private static JSONObject row(String id, String label, JSONObject... lines) throws Exception {
        return new JSONObject().put("id", id).put("label", label).put("how", id + ": developer notes, never shown")
            .put("lines", new JSONArray(Arrays.asList(lines)));
    }

    private static JSONObject host(String item, String result, String group, String why) throws Exception {
        JSONObject l = line("info", item, result, group).put("via", "not listed");
        if (why != null) l.put("why", why);
        return l;
    }

    private static JSONObject field(String state, String item, String result, String group) throws Exception {
        return line(state, item, result, group).put("via", "cluster entry");
    }

    /** Each reason once, with its hosts; the built-in addresses last with the companion's own reason. */
    @Test public void acceptedGroupedByReason() throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray()
                .put(row("main", "Main API",
                    field("ok", "onyxHostBaseUrl", "libreboox", "libreboox"),
                    host("data.boox.com", "open (1.2.3.4)", "not_filtered", "Handwriting."),
                    host("en-data.boox.com", "open (1.2.3.5)", "not_filtered", "Handwriting."),
                    host("eur.boox.com", "open (1.2.3.6)", "libreboox", null)))
                .put(row("ntp", "Time server",
                    host("ntp1.boox.com", "open (1.2.3.7)", "not_filtered", "Sets the clock."),
                    host("ntp2.boox.com", "no DNS answer", "not_filtered", "Sets the clock.")))
                .put(row("discovery", "Server discovery", line("ok", "index1.boox.com", "DNS → 0.0.0.0", "blocked"))))
            .put("notMeasured", new JSONArray().put("59.41.197.202"));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        assertEquals(List.of(
            new Overview.Accepted("Handwriting.", List.of("data.boox.com", "en-data.boox.com")),
            new Overview.Accepted("Sets the clock.", List.of("ntp1.boox.com", "ntp2.boox.com")),
            new Overview.Accepted(Overview.NOT_MEASURABLE_WHY, List.of("59.41.197.202"))), o.accepted());
        assertEquals(5, o.count(Overview.Group.NOT_FILTERED));
        assertEquals("data.boox.com · en-data.boox.com", Overview.joined(o.accepted().get(0).hosts()));
    }

    /** One entry per service, by its label, with the hosts it replaces; no field names, no results. */
    @Test public void sentToLibrebooxByServiceWithReplaces() throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray()
                .put(row("main", "Main API (account, sync control, AI, library, telemetry)",
                    field("ok", "onyxHostBaseUrl", "libreboox", "libreboox"),
                    host("data.boox.com", "open (1.2.3.4)", "not_filtered", "Handwriting."),
                    host("en-data.boox.com", "open (1.2.3.5)", "not_filtered", "Handwriting."),
                    host("eur.boox.com", "open (1.2.3.6)", "libreboox", null),
                    host("en-lon.boox.com", "no DNS answer", "libreboox", null)))
                .put(row("content", "Content host, Send2Boox",
                    field("ok", "onyxContentHostBaseUrl", "libreboox", "libreboox"),
                    field("fail", "onyxSend2BooxHostBaseUrl", "missing", "problem"),
                    host("send2boox.com", "open (1.2.3.8)", "libreboox", null)))
                .put(row("templates", "Template Hub", field("info", "onyxMaterialHostBaseUrl", "absent (older firmware)", "info")))
                .put(row("discovery", "Server discovery", host("index1.boox.com", "DNS → libreboox", "libreboox", null)))
                .put(row("ntp", "Time server", host("ntp1.boox.com", "open (1.2.3.7)", "not_filtered", "Sets the clock."))));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        List<Overview.Service> s = o.services();
        assertEquals(4, s.size());
        assertEquals(new Overview.Service("Main API (account, sync control, AI, library, telemetry)", Overview.Note.SENT,
            List.of("eur.boox.com", "en-lon.boox.com")), s.get(0));
        // en-data.boox.com and data.boox.com are accepted (handwriting), not replaced
        assertFalse(s.get(0).replaces().contains("data.boox.com"));
        assertFalse(s.get(0).replaces().contains("en-data.boox.com"));
        assertEquals(new Overview.Service("Content host, Send2Boox", Overview.Note.NOT_SENT, List.of("send2boox.com")), s.get(1));
        assertEquals(new Overview.Service("Template Hub", Overview.Note.NOT_IN_FIRMWARE, List.of()), s.get(2));
        assertEquals(new Overview.Service("Server discovery", Overview.Note.SENT, List.of("index1.boox.com")), s.get(3));
        // the failing field is a problem named by its service, never by the field or a URL
        assertEquals(List.of("Content host, Send2Boox: not sent to libreboox"), o.problems());
        assertEquals(List.of(new Overview.Accepted("Handwriting.", List.of("data.boox.com", "en-data.boox.com")),
            new Overview.Accepted("Sets the clock.", List.of("ntp1.boox.com"))), o.accepted());
    }

    /** Several failing fields of one service: one problem line; an unreadable cluster entry says so. */
    @Test public void clusterProblemsNamedByService() throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray()
                .put(row("replication", "Sync (notes, reader data, messages)",
                    field("fail", "onyxCouchbaseWSSHost", "wss://cb.boox.com/neocloud", "problem"),
                    field("fail", "onyxMessageReplicator", "missing", "problem")))
                .put(row("main", "Main API", field("info", "onyxHostBaseUrl", "unreadable", "info"))));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        assertEquals(List.of("Sync (notes, reader data, messages): not sent to libreboox"), o.problems());
        assertEquals(Overview.Note.NOT_SENT, o.services().get(0).note());
        assertEquals(Overview.Note.UNREADABLE, o.services().get(1).note());
        for (String p : o.problems()) assertFalse(p, p.contains("wss://") || p.contains("onyx"));
    }

    /** The owner's own entries stay in Your entries, even when libreboox's address answers them. */
    @Test public void ownEntriesNeverAService() throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray()
            .put(row("custom", "Your entries",
                line("ok", "ads.example.com", "DNS → libreboox", "libreboox").put("via", "your entry"),
                line("ok", "b.example.com", "DNS → 0.0.0.0", "custom").put("via", "your entry"))));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        assertTrue(o.services().isEmpty());
        assertEquals(List.of("ads.example.com", "b.example.com"), hosts(o.sections().get(Overview.Group.CUSTOM)));
    }

    /** An older libreboox sends no why: the row's label heads its hosts, never its developer notes. */
    @Test public void oldServerAcceptedHeadedByLabel() throws Exception {
        JSONObject r = new JSONObject().put("rows", new JSONArray()
            .put(row("ntp", "Time server", host("ntp1.boox.com", "open (1.2.3.7)", "not_filtered", null),
                host("ntp2.boox.com", "open (1.2.3.8)", "not_filtered", "  "))));
        Overview o = Overview.from(r, FilterState.Kind.ON, 5);
        assertEquals(List.of(new Overview.Accepted("Time server", List.of("ntp1.boox.com", "ntp2.boox.com"))), o.accepted());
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
        // the cluster field and the host answered by libreboox: one service (the test's single row)
        assertEquals(1, o.services().size());
        assertEquals(List.of("b.boox.com"), o.services().get(0).replaces());
        // not listed lines, then the server's notMeasured addresses; unmeasured and settings lines are info (hidden)
        assertEquals(List.of("c.example.com"), o.accepted().get(0).hosts());
        assertEquals(List.of("59.41.197.202", "119.23.143.188"), o.accepted().get(1).hosts());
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
