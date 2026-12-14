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
        String phase, conflict;
        Provisioning.Connection connection = Provisioning.Connection.CONNECTED;
        String askedBase;
        boolean armed, busy;
        String startedBase, startedCode;
        Provisioning.Done done;
        public String installationId() { touched.add("installationId"); return "6f1c2a8e-1d2b-4c3d-9e8f-0a1b2c3d4e5f"; }
        public String connectionPhase() { touched.add("phase"); return phase; }
        public Provisioning.Connection connection(String base) { touched.add("connection"); askedBase = base; return connection; }
        public String conflictingPackage() { touched.add("conflict"); return conflict; }
        public boolean start(String base, String code, Provisioning.Done d) {
            touched.add("start"); if (busy) return false;
            startedBase = base; startedCode = code; done = d; busy = true; return true;
        }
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
        for (String method : new String[]{"whoami", "provision", "status", "finish", "no-such-method"}) {
            Fake device = new Fake();
            try {
                as(APP, device).call(method, extras("url", "https://libreboox.example", "code", "ABCDEF", "record", "{}"));
                fail(method + " not refused");
            } catch (SecurityException expected) { }
            assertTrue(method + " touched " + device.touched, device.touched.isEmpty());
            assertFalse(device.armed); assertNull(device.startedCode);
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
    private static Map<String, String> provision(Fake device) {
        return as(SHELL, device).call("provision", extras("url", "https://libreboox.example", "code", "ABCDEF"));
    }
    @Test public void connected_already_only_for_a_live_connection_to_this_server() {
        Fake device = new Fake(); device.phase = "active";
        Map<String, String> r = provision(device);
        assertEquals("false", r.get("ok")); assertEquals("connected-already", r.get("reason")); assertEquals("active", r.get("phase"));
        assertEquals("https://libreboox.example", device.askedBase); assertNull(device.startedCode);
    }
    @Test public void an_active_journal_that_is_not_a_live_connection_needs_unenroll() {
        for (Provisioning.Connection c : new Provisioning.Connection[]{Provisioning.Connection.NOT_CONFIRMED, Provisioning.Connection.OTHER_SERVER}) {
            Fake device = new Fake(); device.phase = "active"; device.connection = c;
            Map<String, String> r = provision(device);
            assertEquals(c.name(), "needs-unenroll", r.get("reason")); assertEquals("active", r.get("phase"));
            assertNull(r.get("forgotten")); assertNull(device.startedCode);
        }
    }
    @Test public void a_tablet_libreboox_removed_needs_unenroll_and_says_so() {
        Fake device = new Fake(); device.phase = "active"; device.connection = Provisioning.Connection.FORGOTTEN;
        Map<String, String> r = provision(device);
        assertEquals("needs-unenroll", r.get("reason")); assertEquals("active", r.get("phase")); assertEquals("true", r.get("forgotten"));
        assertNull(device.startedCode);
    }
    @Test public void every_unfinished_or_failed_phase_needs_unenroll_never_connected_already() {
        for (String phase : new String[]{"prepared", "pause_requested", "paused", "configure_requested", "configured", "refresh_requested",
                "refreshed", "switch_requested", "switched", "catalog_restore_requested", "login_requested", "authenticated",
                "enable_requested", "failed", "restore_requested", "suspended", "something_new"}) {
            Fake device = new Fake(); device.phase = phase;
            Map<String, String> r = provision(device);
            assertEquals(phase, "false", r.get("ok")); assertEquals(phase, "needs-unenroll", r.get("reason"));
            assertEquals(phase, r.get("phase")); assertNull(device.startedCode);
            // Only an active journal is worth asking the live tablet and the server about.
            assertFalse(phase, device.touched.contains("connection"));
        }
    }
    @Test public void an_unenroll_that_could_not_sign_back_in_may_be_set_up_again() {
        Fake device = new Fake(); device.phase = "needs_signin";
        assertEquals("started", provision(device).get("ok")); assertEquals("ABCDEF", device.startedCode);
    }
    @Test public void installed_powersync_is_its_own_reason() {
        for (String phase : new String[]{null, "active"}) {
            Fake device = new Fake(); device.phase = phase; device.conflict = "dev.aragonite.powersync.client";
            Map<String, String> r = provision(device);
            assertEquals("false", r.get("ok")); assertEquals("powersync-installed", r.get("reason"));
            assertEquals("dev.aragonite.powersync.client", r.get("package")); assertNull(device.startedCode);
        }
    }
    @Test public void refusal_values_parse_from_the_bundle_line() {
        Fake device = new Fake(); device.phase = "active"; device.connection = Provisioning.Connection.FORGOTTEN;
        for (String v : provision(device).values()) assertFalse(v, v.matches(".*[,{}=].*"));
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
    @Test public void record_methods_are_unknown() {
        Provisioning p = as(SHELL, new Fake());
        for (String method : new String[]{"record-get", "record-put"}) {
            Map<String, String> r = p.call(method, extras("record", "{}"));
            assertEquals(method, "false", r.get("ok")); assertEquals(method, "unknown-method", r.get("reason"));
        }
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
