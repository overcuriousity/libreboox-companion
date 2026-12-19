package dev.overcuriousity.libreboox.companion;

/**
 * The filter and another VPN take turns: the companion never takes Android's VPN slot from a VPN
 * that is there or may be there. Pure decisions, used by {@link FilterControl}.
 */
final class ResumePolicy {
    /** VPN networks while our own filter is down: any VPN then is another app's. */
    enum Vpn { NONE, PRESENT, UNKNOWN }

    enum Resume { WAIT, RESUME, GIVE_UP }

    /** What apply() does, in this order: switch, list, running, other VPN, then prepare() and start. */
    enum Step { OFF, NO_LIST, RUNNING, WAIT_VPN, START }

    /**
     * After a revoke, a VPN must show up within this time, or nobody took the slot (the owner
     * disconnected us in Android's dialog). WireGuard's establish() follows its prepare() (our
     * revoke) within about a second.
     */
    static final long GRACE_MS = 30_000L;

    private ResumePolicy() { }

    /**
     * @param sawForeignVpn a VPN was seen since the revoke (or the pause began with one present)
     * @param now VPN networks now
     * @param msSinceRevoke negative when unknown (revoked in an earlier boot)
     */
    static Resume decide(boolean sawForeignVpn, Vpn now, long msSinceRevoke) {
        if (now != Vpn.NONE) return Resume.WAIT; // there, or maybe there: never take the slot
        if (sawForeignVpn) return Resume.RESUME;
        if (msSinceRevoke >= 0 && msSinceRevoke < GRACE_MS) return Resume.WAIT; // the other VPN may still be connecting
        return Resume.GIVE_UP;
    }

    static Step next(boolean switchOn, boolean hasList, boolean running, Vpn vpn) {
        if (!switchOn) return Step.OFF;
        if (!hasList) return Step.NO_LIST;
        if (running) return Step.RUNNING;
        if (vpn != Vpn.NONE) return Step.WAIT_VPN;
        return Step.START;
    }

    /**
     * True when a running tunnel must be stopped: the switch is off or no list is stored, e.g. a
     * switch-off raced an in-flight start and the tunnel came up afterwards.
     */
    static boolean stopTunnel(Step step, boolean running) {
        return running && (step == Step.OFF || step == Step.NO_LIST);
    }
}
