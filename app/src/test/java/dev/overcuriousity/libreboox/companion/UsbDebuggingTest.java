package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsbDebuggingTest {
    private static final class Fake implements UsbDebugging.Device {
        JSONObject flag;
        int bootCount = 7, adb = 1, writes;
        boolean permitted = true, ignoresWrite;
        public int bootCount() { return bootCount; }
        public int adbEnabled() { return adb; }
        public void disableAdb() { writes++; if (!permitted) throw new SecurityException("WRITE_SECURE_SETTINGS"); if (!ignoresWrite) adb = 0; }
        public JSONObject flag() { return flag; }
        public void writeFlag(JSONObject value) { flag = value; }
        public void clearFlag() { flag = null; }
    }
    private static Fake armedThenRebooted() throws Exception {
        Fake d = new Fake(); UsbDebugging.arm(d); d.bootCount++; return d;
    }
    @Test public void not_armed_does_nothing() throws Exception {
        Fake d = new Fake();
        assertEquals(UsbDebugging.Outcome.NOT_ARMED, UsbDebugging.apply(d, true));
        assertEquals(0, d.writes); assertEquals(1, d.adb);
    }
    @Test public void after_boot_turns_adb_off_and_clears_the_flag() throws Exception {
        Fake d = armedThenRebooted();
        assertEquals(UsbDebugging.Outcome.OFF, UsbDebugging.apply(d, true));
        assertEquals(0, d.adb); assertNull(d.flag);
    }
    @Test public void process_start_in_the_same_boot_waits_for_the_reboot() throws Exception {
        // Switching adb off before the shell's reboot request lands would cancel the reboot (S0).
        Fake d = new Fake(); UsbDebugging.arm(d);
        assertEquals(UsbDebugging.Outcome.WAITING_FOR_REBOOT, UsbDebugging.apply(d, false));
        assertEquals(0, d.writes); assertNotNull(d.flag);
    }
    @Test public void process_start_after_a_reboot_acts() throws Exception {
        Fake d = armedThenRebooted();
        assertEquals(UsbDebugging.Outcome.OFF, UsbDebugging.apply(d, false));
        assertNull(d.flag);
    }
    @Test public void unknown_boot_count_never_switches_adb_off() throws Exception {
        // Without a boot count a stale flag cannot be told from a fresh one: only the notice.
        Fake d = new Fake(); d.bootCount = -1; UsbDebugging.arm(d);
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, false));
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        assertEquals(0, d.writes); assertEquals(1, d.adb); assertTrue(UsbDebugging.stillOn(d));
    }
    @Test public void unknown_current_boot_count_never_switches_adb_off() throws Exception {
        Fake d = new Fake(); UsbDebugging.arm(d); d.bootCount = -1;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        assertEquals(0, d.writes); assertTrue(UsbDebugging.stillOn(d));
    }
    @Test public void missing_permission_keeps_the_flag_and_says_still_on() throws Exception {
        Fake d = armedThenRebooted(); d.permitted = false;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        assertNotNull(d.flag); assertTrue(UsbDebugging.stillOn(d));
    }
    @Test public void flag_cleared_only_after_read_back() throws Exception {
        Fake d = armedThenRebooted(); d.ignoresWrite = true;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        assertNotNull(d.flag);
    }
    @Test public void still_on_notice_only_after_a_reboot_with_adb_on() throws Exception {
        Fake d = new Fake(); assertFalse(UsbDebugging.stillOn(d));
        UsbDebugging.arm(d); assertFalse(UsbDebugging.stillOn(d));
        d.bootCount++; assertTrue(UsbDebugging.stillOn(d));
        d.adb = 0; assertFalse(UsbDebugging.stillOn(d));
    }
    @Test public void manual_off_after_still_on_clears_the_notice() throws Exception {
        Fake d = armedThenRebooted(); d.permitted = false;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        d.adb = 0; d.bootCount++;
        assertEquals(UsbDebugging.Outcome.OFF, UsbDebugging.apply(d, true));
        assertNull(d.flag); assertFalse(UsbDebugging.stillOn(d));
    }
    @Test public void missing_grant_but_adb_already_off_is_off() throws Exception {
        Fake d = armedThenRebooted(); d.permitted = false; d.adb = 0;
        assertEquals(UsbDebugging.Outcome.OFF, UsbDebugging.apply(d, true));
        assertNull(d.flag);
    }
    @Test public void stale_flag_never_turns_adb_off_in_a_later_session() throws Exception {
        // Armed at boot 7; a week later (boot 12) an Update reinstalls and the process starts.
        Fake d = new Fake(); UsbDebugging.arm(d); d.bootCount = 12;
        UsbDebugging.apply(d, false);
        assertEquals(0, d.writes); assertEquals(1, d.adb);
        UsbDebugging.apply(d, true); d.bootCount++; UsbDebugging.apply(d, false);
        assertEquals(0, d.writes); assertEquals(1, d.adb);
        assertTrue(UsbDebugging.stillOn(d));
    }
    @Test public void one_attempt_only_in_the_boot_after_arming() throws Exception {
        // Failed at boot 8 (no grant); later in boot 8 an Update grants it and restarts the process.
        Fake d = armedThenRebooted(); d.permitted = false;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, true));
        d.permitted = true; int before = d.writes;
        assertEquals(UsbDebugging.Outcome.STILL_ON, UsbDebugging.apply(d, false));
        assertEquals(before, d.writes); assertEquals(1, d.adb);
    }
    @Test public void home_screen_notice_says_adb_is_on_when_nothing_will_switch_it_off() throws Exception {
        // A setup that failed before libreboox's finish never armed the switch-off.
        Fake d = new Fake();
        assertEquals(UsbDebugging.Notice.ON, UsbDebugging.notice(d));
        d.adb = 0;
        assertEquals(UsbDebugging.Notice.NONE, UsbDebugging.notice(d));
    }
    @Test public void home_screen_notice_is_quiet_while_the_switch_off_waits_for_its_reboot() throws Exception {
        Fake d = new Fake(); UsbDebugging.arm(d);
        assertEquals(UsbDebugging.Notice.NONE, UsbDebugging.notice(d));
    }
    @Test public void home_screen_notice_says_still_on_after_a_failed_switch_off() throws Exception {
        Fake d = armedThenRebooted(); d.permitted = false;
        UsbDebugging.apply(d, true);
        assertEquals(UsbDebugging.Notice.STILL_ON, UsbDebugging.notice(d));
        // Frozen at boot: armed, rebooted, never applied.
        assertEquals(UsbDebugging.Notice.STILL_ON, UsbDebugging.notice(armedThenRebooted()));
    }
    @Test public void disarm_clears() throws Exception {
        Fake d = new Fake(); UsbDebugging.arm(d); UsbDebugging.disarm(d);
        assertNull(d.flag);
    }
}
