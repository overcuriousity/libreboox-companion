package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;

/**
 * Switches USB debugging off after the installer's {@code finish} (ledger ruling after S0): the
 * shell only requests the reboot, because switching adb off from the shell kills the shell before
 * the reboot request lands. The flag is armed with the boot count, and adb is switched off only in
 * a later boot, then read back; the flag is cleared only once adb reads 0.
 */
final class UsbDebugging {
    enum Outcome { NOT_ARMED, WAITING_FOR_REBOOT, OFF, STILL_ON }
    interface Device {
        /** Settings.Global.BOOT_COUNT, or -1 when unknown. */
        int bootCount();
        int adbEnabled();
        /** Needs WRITE_SECURE_SETTINGS (granted by the installer); throws SecurityException otherwise. */
        void disableAdb() throws Exception;
        JSONObject flag() throws Exception;
        void writeFlag(JSONObject value) throws Exception;
        void clearFlag() throws Exception;
    }
    private UsbDebugging() {}

    static void arm(Device d) throws Exception { d.writeFlag(new JSONObject().put("bootCount", d.bootCount())); }

    private static boolean rebootedSince(JSONObject flag, Device d) {
        int armed = flag.optInt("bootCount", -1), now = d.bootCount();
        return armed >= 0 && now > armed;
    }

    /** {@code bootCompleted}: called from BOOT_COMPLETED, which always follows the arming boot. */
    static Outcome apply(Device d, boolean bootCompleted) throws Exception {
        JSONObject flag = d.flag();
        if (flag == null) return Outcome.NOT_ARMED;
        if (!bootCompleted && !rebootedSince(flag, d)) return Outcome.WAITING_FOR_REBOOT;
        try { d.disableAdb(); } catch (SecurityException missingGrant) { return Outcome.STILL_ON; }
        if (d.adbEnabled() != 0) return Outcome.STILL_ON;
        d.clearFlag();
        return Outcome.OFF;
    }

    /** The owner must be told: the installer finished, the tablet restarted, adb is still on. */
    static boolean stillOn(Device d) throws Exception {
        JSONObject flag = d.flag();
        return flag != null && rebootedSince(flag, d) && d.adbEnabled() != 0;
    }
}
