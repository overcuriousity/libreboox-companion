package dev.overcuriousity.libreboox.companion;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProvisioningTest {
    private static final int SHELL = 2000, APP = 10123;
    /** Records every touch so a refused caller can be shown to have changed (and read) nothing. */
    private static class Fake implements Provisioning.Device {
        final List<String> touched = java.util.Collections.synchronizedList(new ArrayList<>());
        String phase;
        JSONObject record;
        boolean armed, busy;
        String startedBase, startedCode;
        Provisioning.Done done;
        public String installationId() { touched.add("installationId"); return "6f1c2a8e-1d2b-4c3d-9e8f-0a1b2c3d4e5f"; }
        public String connectionPhase() { touched.add("phase"); return phase; }
        public boolean start(String base, String code, Provisioning.Done d) {
            touched.add("start"); if (busy) return false;
            startedBase = base; startedCode = code; done = d; busy = true; return true;
        }
        public JSONObject readRecord() { touched.add("readRecord"); return record; }
        public void writeRecord(JSONObject value) { touched.add("writeRecord"); record = value; }
        public void armUsbDebuggingOff() { touched.add("arm"); armed = true; }
        public void disarmUsbDebuggingOff() { touched.add("disarm"); armed = false; }
        public String reason(Exception e) { return e instanceof UserError ? "error_" + ((UserError)e).message : "unexpected"; }
    }
    private static Map<String, String> extras(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
    private static Provisioning as(int uid, Fake device) { return new Provisioning(() -> uid, device); }

    @Test public void every_method_refuses_another_app_and_touches_nothing() {
        for (String method : new String[]{"whoami", "provision", "status", "record-get", "record-put", "finish", "no-such-method"}) {
            Fake device = new Fake();
            try {
                as(APP, device).call(method, extras("url", "https://libreboox.example", "code", "ABCDEF", "record", "{}"));
                fail(method + " not refused");
            } catch (SecurityException expected) { }
            assertTrue(method + " touched " + device.touched, device.touched.isEmpty());
            assertNull(device.record); assertFalse(device.armed); assertNull(device.startedCode);
        }
    }
    @Test public void root_is_not_the_shell() {
        Fake device = new Fake();
        try { as(0, device).call("whoami", extras()); fail(); } catch (SecurityException expected) { }
        assertTrue(device.touched.isEmpty());
    }
    @Test public void whoami_returns_the_installation_id() {
        Map<String, String> r = as(SHELL, new Fake()).call("whoami", extras());
        assertEquals("true", r.get("ok"));
        assertEquals("6f1c2a8e-1d2b-4c3d-9e8f-0a1b2c3d4e5f", r.get("installationId"));
    }
    @Test public void provision_refuses_what_safe_url_refuses() {
        for (String url : new String[]{"http://libreboox.example", "https://libreboox.example/path", "https://user:pw@libreboox.example", "not a url", ""}) {
            Fake device = new Fake();
            Map<String, String> r = as(SHELL, device).call("provision", extras("url", url, "code", "ABCDEF"));
            assertEquals(url, "false", r.get("ok")); assertEquals(url, "bad-url", r.get("reason"));
            assertNull(device.startedCode);
        }
    }
    @Test public void provision_refuses_a_boox_host() {
        for (String url : new String[]{"https://boox.com", "https://eu.send2boox.com", "https://119.23.143.188"}) {
            Fake device = new Fake();
            Map<String, String> r = as(SHELL, device).call("provision", extras("url", url, "code", "ABCDEF"));
            assertEquals(url, "boox-host", r.get("reason")); assertNull(device.startedCode);
        }
    }
    @Test public void provision_needs_a_code() {
        Fake device = new Fake();
        Map<String, String> r = as(SHELL, device).call("provision", extras("url", "https://libreboox.example", "code", "  "));
        assertEquals("missing-code", r.get("reason")); assertNull(device.startedCode);
    }
    @Test public void provision_refuses_while_a_connection_exists() {
        for (String phase : new String[]{"active", "suspended", "failed", "prepared"}) {
            Fake device = new Fake(); device.phase = phase;
            Map<String, String> r = as(SHELL, device).call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF"));
            assertEquals(phase, "false", r.get("ok")); assertEquals(phase, "connected-already", r.get("reason"));
            assertEquals(phase, r.get("phase")); assertNull(device.startedCode);
        }
    }
    @Test public void provision_after_a_return_starts_with_the_normalised_origin() {
        Fake device = new Fake(); device.phase = "restored";
        Provisioning p = as(SHELL, device);
        Map<String, String> r = p.call("provision", extras("url", "https://LibreBoox.example:443/", "code", " ABCDEF "));
        assertEquals("started", r.get("ok"));
        assertEquals("https://libreboox.example", device.startedBase); assertEquals("ABCDEF", device.startedCode);
        assertEquals("running", p.call("status", extras()).get("state"));
    }
    @Test public void second_provision_while_running_is_busy() {
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        p.call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF"));
        Map<String, String> r = p.call("provision", extras("url", "https://libreboox.example", "code", "GHIJKL"));
        assertEquals("busy", r.get("reason")); assertEquals("ABCDEF", device.startedCode);
    }
    @Test public void status_reports_outcomes() {
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        assertEquals("idle", p.call("status", extras()).get("state"));
        p.call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF"));
        device.busy = false; device.done.finish(new UserError(42));
        assertEquals("failed:error_42", p.call("status", extras()).get("state"));
        p.call("provision", extras("url", "https://libreboox.example", "code", "GHIJKL"));
        device.busy = false; device.phase = "active"; device.done.finish(null);
        assertEquals("connected", p.call("status", extras()).get("state"));
    }
    @Test public void status_reads_an_existing_connection_after_a_restart() {
        Fake device = new Fake(); device.phase = "active";
        assertEquals("connected", as(SHELL, device).call("status", extras()).get("state"));
    }
    @Test public void record_round_trips_byte_exact() throws Exception {
        String record = "{\"v\":1, \"steps\" : [{\"id\":\"grant\",\"before\":\"a=b,c}{ é ✓\"}],\n\"x\":null}";
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        assertEquals("true", p.call("record-put", extras("record", record)).get("ok"));
        // The stored form goes through JSON text, as PrivateState does.
        device.record = new JSONObject(device.record.toString());
        Map<String, String> r = p.call("record-get", extras());
        assertEquals("true", r.get("ok"));
        String encoded = r.get("record");
        assertFalse(encoded, encoded.matches(".*[,{}=:\\s].*"));
        assertArrayEquals(record.getBytes(StandardCharsets.UTF_8), Base64.getUrlDecoder().decode(encoded));
    }
    @Test public void record_get_without_a_record() {
        Map<String, String> r = as(SHELL, new Fake()).call("record-get", extras());
        assertEquals("false", r.get("ok")); assertEquals("no-record", r.get("reason"));
    }
    @Test public void record_put_refuses_bad_or_large_records() {
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        assertEquals("bad-record", p.call("record-put", extras("record", "not json")).get("reason"));
        assertEquals("bad-record", p.call("record-put", extras("record", "[1,2]")).get("reason"));
        assertEquals("bad-record", p.call("record-put", extras()).get("reason"));
        assertEquals("bad-record", p.call("record-put", extras("record", "{} junk")).get("reason"));
        assertEquals("bad-record", p.call("record-put", extras("record", "{\"a\":1}{\"b\":2}")).get("reason"));
        String big = "{\"a\":\"" + "x".repeat(65536) + "\"}";
        assertEquals("record-too-large", p.call("record-put", extras("record", big)).get("reason"));
        assertNull(device.record);
        String limit = "{\"a\":\"" + "x".repeat(65536 - 8) + "\"}";
        assertEquals(65536, limit.length());
        assertEquals("true", p.call("record-put", extras("record", limit)).get("ok"));
    }
    @Test public void record_put_replaces() {
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        p.call("record-put", extras("record", "{\"a\":1}"));
        p.call("record-put", extras("record", "{\"b\":2}"));
        assertArrayEquals("{\"b\":2}".getBytes(StandardCharsets.UTF_8), Base64.getUrlDecoder().decode(p.call("record-get", extras()).get("record")));
    }
    @Test public void finish_arms_and_other_calls_disarm() {
        Fake device = new Fake(); Provisioning p = as(SHELL, device);
        assertEquals("true", p.call("finish", extras()).get("ok")); assertTrue(device.armed);
        p.call("whoami", extras()); assertFalse(device.armed);
    }
    @Test public void unknown_method_from_the_shell_is_a_reason() {
        Map<String, String> r = as(SHELL, new Fake()).call("nope", extras());
        assertEquals("false", r.get("ok")); assertEquals("unknown-method", r.get("reason"));
    }
    @Test public void record_put_allows_trailing_whitespace() {
        assertEquals("true", as(SHELL, new Fake()).call("record-put", extras("record", "{\"a\":1}\n")).get("ok"));
    }
    @Test public void concurrent_provisions_start_once() throws Exception {
        for (int round = 0; round < 50; round++) {
            java.util.concurrent.atomic.AtomicInteger starts = new java.util.concurrent.atomic.AtomicInteger();
            Provisioning.Device device = new Fake() {
                @Override public boolean start(String base, String code, Provisioning.Done d) { starts.incrementAndGet(); return true; }
            };
            Provisioning p = as(SHELL, (Fake)device);
            int n = 8; java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(n);
            List<Thread> threads = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Thread t = new Thread(() -> {
                    try { barrier.await(); } catch (Exception e) { throw new RuntimeException(e); }
                    p.call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF"));
                });
                threads.add(t); t.start();
            }
            for (Thread t : threads) t.join();
            assertEquals(1, starts.get());
            assertEquals("running", p.call("status", extras()).get("state"));
        }
    }
    @Test public void losing_a_start_restores_the_previous_state() {
        Fake device = new Fake(); device.busy = true; Provisioning p = as(SHELL, device);
        assertEquals("busy", p.call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF")).get("reason"));
        assertEquals("idle", p.call("status", extras()).get("state"));
    }
}
