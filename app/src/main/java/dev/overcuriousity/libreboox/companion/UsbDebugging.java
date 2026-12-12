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
    /** arm, disarm and apply never interleave (process-start thread vs. provider calls). */
    private static final Object LOCK = new Object();
    /** Left behind after the one attempt failed or the flag went stale: only shows the notice. */
    private static final String NOTICE = "notice";

    static void arm(Device d) throws Exception {
        synchronized (LOCK) { d.writeFlag(new JSONObject().put("bootCount", d.bootCount())); }
    }
    static void disarm(Device d) throws Exception {
        synchronized (LOCK) { d.clearFlag(); }
    }

    /**
     * Acts only in the boot right after arming (armed + 1), or on BOOT_COMPLETED when the boot count
     * is unknown; one attempt, then at most a notice. A flag from an older boot never switches adb
     * off: by then the owner may have switched it on for a new session (Update, Undo).
     */
    static Outcome apply(Device d, boolean bootCompleted) throws Exception {
        synchronized (LOCK) {
            JSONObject flag = d.flag();
            if (flag == null) return Outcome.NOT_ARMED;
            // Off already (by us earlier, or by the owner's hand): nothing left to do or to say.
            if (d.adbEnabled() == 0) { d.clearFlag(); return Outcome.OFF; }
            if (flag.optBoolean(NOTICE)) return Outcome.STILL_ON;
            int armed = flag.optInt("bootCount", -1), now = d.bootCount();
            boolean known = armed >= 0 && now >= 0;
            if (known && now <= armed) return Outcome.WAITING_FOR_REBOOT;
            boolean due = known ? now == armed + 1 : bootCompleted;
            if (!known && !bootCompleted) return Outcome.WAITING_FOR_REBOOT;
            if (due) {
                try { d.disableAdb(); } catch (SecurityException missingGrant) { /* read back below */ }
                if (d.adbEnabled() == 0) { d.clearFlag(); return Outcome.OFF; }
            }
            d.writeFlag(new JSONObject().put(NOTICE, true));
            return Outcome.STILL_ON;
        }
    }

    /** The owner must be told: the installer finished, the tablet restarted, adb is still on. */
    static boolean stillOn(Device d) throws Exception {
        synchronized (LOCK) {
            JSONObject flag = d.flag();
            if (flag == null || d.adbEnabled() == 0) return false;
            if (flag.optBoolean(NOTICE)) return true;
            int armed = flag.optInt("bootCount", -1), now = d.bootCount();
            return armed >= 0 && now > armed;
        }
    }
}
