package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;

/**
 * The DNS filter's state, the single place the UI reads it from. Two parts: the owner's switch and
 * the "hint shown until switched on once" flag, persisted as {@code {"on":bool,"hintDone":bool}};
 * and what the service last reported, kept in memory only (a new process starts at OFF until
 * {@link FilterControl#apply} has looked). Pure Java: the store is a small interface.
 *
 * <p>Nothing here ever means "no internet": every kind except ON leaves Android's normal DNS.
 */
final class FilterState {
    enum Kind { OFF, STARTING, ON, PAUSED_OTHER_VPN, NOT_ALLOWED, NO_LIST }

    interface Store {
        /** The saved switch, or null when never saved. */
        JSONObject read() throws Exception;
        void write(JSONObject value) throws Exception;
        /** True when a block list is stored (the filter can start offline and at boot). */
        boolean hasList() throws Exception;
    }

    private final Store store;
    private boolean on, hintDone;
    /** What the service last reported; meaningful only while the switch is on. */
    private Kind reported = Kind.OFF;

    FilterState(Store store) {
        this.store = store;
        JSONObject saved = null;
        try {
            saved = store.read();
        } catch (Exception unreadable) {
            // A broken file means off: the safe side, the internet keeps normal DNS.
        }
        if (saved != null) {
            on = saved.optBoolean("on", false);
            hintDone = saved.optBoolean("hintDone", false);
        }
    }

    synchronized boolean switchOn() { return on; }

    /** The owner's switch. Persisted first; on a failed write nothing changes and the error is thrown. */
    synchronized void setSwitch(boolean value) throws Exception {
        boolean hint = hintDone || value;
        store.write(new JSONObject().put("on", value).put("hintDone", hint));
        on = value;
        hintDone = hint;
        reported = value ? Kind.STARTING : Kind.OFF;
    }

    /** Switch on and a stored list exists. */
    synchronized boolean shouldStart() { return on && hasList(); }

    synchronized Kind kind() {
        if (!on) return Kind.OFF;
        if (!hasList()) return Kind.NO_LIST;
        return reported;
    }

    /** The tunnel is up. */
    synchronized void onStarted() { if (on) reported = Kind.ON; }

    /** Another app took Android's VPN slot. */
    synchronized void onRevoked() { if (on) reported = Kind.PAUSED_OTHER_VPN; }

    /** No other VPN is left; true (and STARTING) when the filter should start again. */
    synchronized boolean onOtherVpnGone() {
        if (!shouldStart()) return false;
        reported = Kind.STARTING;
        return true;
    }

    /** A pause ended without resuming (no other VPN ever showed up): shown as OFF. */
    synchronized void onPauseEnded() { if (reported == Kind.PAUSED_OTHER_VPN) reported = Kind.OFF; }

    /** VpnService.prepare() wants the consent dialog; only the owner can give it, from the app. */
    synchronized void onPermissionMissing() { if (on) reported = Kind.NOT_ALLOWED; }

    /** The service ended without being asked to (failure, refused start): shown as OFF. */
    synchronized void onStopped() {
        if (reported == Kind.STARTING || reported == Kind.ON) reported = Kind.OFF;
    }

    /** The home screen's "the filter exists and is off" hint, until switched on once or dismissed. */
    synchronized boolean hintPending() { return !hintDone; }

    synchronized void hintDone() throws Exception {
        if (hintDone) return;
        store.write(new JSONObject().put("on", on).put("hintDone", true));
        hintDone = true;
    }

    /** True when a block list is stored. */
    synchronized boolean listStored() { return hasList(); }

    private boolean hasList() {
        try {
            return store.hasList();
        } catch (Exception e) {
            return false;
        }
    }
}
