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
    @Test public void unknown_boot_count_only_acts_on_boot_completed() throws Exception {
        Fake d = new Fake(); d.bootCount = -1; UsbDebugging.arm(d);
        assertEquals(UsbDebugging.Outcome.WAITING_FOR_REBOOT, UsbDebugging.apply(d, false));
        assertEquals(UsbDebugging.Outcome.OFF, UsbDebugging.apply(d, true));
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
}
