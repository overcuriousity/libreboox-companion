package dev.overcuriousity.libreboox.companion;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectionProbeTest {
    private static InetAddress ip(String s) throws UnknownHostException { return InetAddress.getByName(s); }

    private static final ConnectionProbe.Resolver FAKE_DNS = host -> {
        switch (host) {
            case "blocked.example": throw new UnknownHostException(host);
            case "sink.example": return new InetAddress[]{ip("0.0.0.0")};
            case "open.example": return new InetAddress[]{ip("0.0.0.0"), ip("203.0.113.5")};
            case "libreboox.test": return new InetAddress[]{ip("192.0.2.10")};
            case "broken.example": throw new IllegalStateException("resolver failed");
            default: return new InetAddress[0];
        }
    };

    @Test public void host_facts_cover_dns_and_tcp() throws Exception {
        List<String> connected = Collections.synchronizedList(new ArrayList<>());
        ConnectionProbe.Connector tcp = (a, port, t) -> { connected.add(a.getHostAddress() + ":" + port); return "open"; };
        JSONObject blocked = ConnectionProbe.host("blocked.example", 443, FAKE_DNS, tcp);
        assertEquals("none", blocked.getString("dns"));
        assertEquals("skipped", blocked.getString("tcp"));
        JSONObject sink = ConnectionProbe.host("sink.example", 443, FAKE_DNS, tcp);
        assertEquals("ok", sink.getString("dns"));
        assertEquals("0.0.0.0", sink.getJSONArray("addresses").getString(0));
        assertEquals("a sinkhole address is never connected to", "skipped", sink.getString("tcp"));
        JSONObject open = ConnectionProbe.host("open.example", 443, FAKE_DNS, tcp);
        assertEquals("open", open.getString("tcp"));
        assertEquals(2, open.getJSONArray("addresses").length());
        JSONObject literal = ConnectionProbe.host("59.41.197.202", 443, h -> { throw new AssertionError("no lookup for " + h); }, tcp);
        assertEquals("skipped", literal.getString("dns"));
        assertEquals("error", ConnectionProbe.host("broken.example", 443, FAKE_DNS, tcp).getString("dns"));
        assertEquals(List.of("203.0.113.5:443", "59.41.197.202:443"), connected);
    }

    @Test public void socket_connector_reports_refused_without_sending() throws Exception {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0, 1, ip("127.0.0.1"))) {
            int port = s.getLocalPort();
            assertEquals("open", ConnectionProbe.SOCKET.connect(ip("127.0.0.1"), port, 1000));
            s.close();
            assertEquals("refused", ConnectionProbe.SOCKET.connect(ip("127.0.0.1"), port, 1000));
        }
    }

    @Test public void flat_cluster_reads_the_active_entry() throws Exception {
        JSONObject entry = new JSONObject()
            .put("clusterHost", new JSONObject().put("onyxHostBaseUrl", "https://libreboox.test").put("n", 1))
            .put("ossConfig", new JSONObject().put("ossNoteBucket", "b"))
            .put("name", "libreboox");
        JSONObject config = new JSONObject().put("curClusterId", "x")
            .put("clusterMap", new JSONObject().put("x", entry).put("y", new JSONObject()));
        JSONObject flat = ConnectionProbe.flatCluster(config);
        assertEquals(2, flat.length());
        assertEquals("https://libreboox.test", flat.getString("clusterHost.onyxHostBaseUrl"));
        assertEquals("b", flat.getString("ossConfig.ossNoteBucket"));
        assertNull(ConnectionProbe.flatCluster(new JSONObject().put("curClusterId", "z").put("clusterMap", new JSONObject())));
        assertNull(ConnectionProbe.flatCluster(null));
    }

    @Test public void report_has_the_shape_libreboox_takes() throws Exception {
        JSONObject reference = new JSONObject().put("version", 1).put("port", 443)
            .put("hosts", new JSONArray().put("blocked.example").put("open.example").put("bad host!"))
            .put("settings", new JSONArray().put("ntp_server").put("private_dns_mode"));
        Map<String, String> settings = new HashMap<>();
        settings.put("ntp_server", "ptbtime1.ptb.de");
        settings.put("adb_enabled", "1");
        JSONObject r = ConnectionProbe.measure(reference, "libreboox.test", null, settings, 7, FAKE_DNS, (a, p, t) -> "timeout");
        assertEquals(1, r.getInt("version"));
        assertEquals(7, r.getLong("measuredAt"));
        assertEquals("192.0.2.10", r.getJSONArray("serverAddresses").getString(0));
        assertTrue(r.isNull("cluster"));
        assertEquals("only asked, set settings", 1, r.getJSONObject("settings").length());
        JSONArray hosts = r.getJSONArray("hosts");
        assertEquals("unfit names are skipped", 2, hosts.length());
        assertEquals("blocked.example", hosts.getJSONObject(0).getString("host"));
        assertEquals("timeout", hosts.getJSONObject(1).getString("tcp"));
        try { ConnectionProbe.measure(new JSONObject().put("version", 2), "h", null, settings, 0, FAKE_DNS, (a, p, t) -> "open"); fail(); }
        catch (java.io.IOException expected) { }
    }

    @Test public void measuresEveryHostLibrebooxAsksFor() throws Exception {
        assertEquals(600, ConnectionProbe.MAX_HOSTS);
        JSONArray names = new JSONArray();
        for (int i = 0; i < 570; i++) names.put("h" + i + ".example");
        JSONObject reference = new JSONObject().put("version", 1).put("port", 443).put("hosts", names).put("settings", new JSONArray());
        JSONObject r = ConnectionProbe.measure(reference, "libreboox.test", null, new java.util.HashMap<>(), 0L,
            h -> new java.net.InetAddress[0], (a, p, t) -> "open");
        assertEquals(570, r.getJSONArray("hosts").length());
    }
}
