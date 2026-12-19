package dev.overcuriousity.libreboox.companion;

import org.junit.Test;
import static dev.overcuriousity.libreboox.companion.ResumePolicy.Resume.*;
import static dev.overcuriousity.libreboox.companion.ResumePolicy.Step;
import static dev.overcuriousity.libreboox.companion.ResumePolicy.Vpn.*;
import static org.junit.Assert.*;

public class ResumePolicyTest {
    // ---- decide: after a revoke, the filter and the other VPN take turns ----

    @Test public void revokeWithoutForeignVpnYetDoesNotRestartImmediately() {
        // WireGuard's prepare() revokes us ~0.1-1 s before its establish(): no VPN visible yet.
        assertEquals(WAIT, ResumePolicy.decide(false, NONE, 0));
        assertEquals(WAIT, ResumePolicy.decide(false, NONE, 500));
        assertEquals(WAIT, ResumePolicy.decide(false, NONE, ResumePolicy.GRACE_MS - 1));
    }

    @Test public void revokeWithoutForeignVpnEverEndsOff() {
        // E.g. the owner tapped Disconnect in Android's VPN dialog: nobody to take turns with.
        assertEquals(GIVE_UP, ResumePolicy.decide(false, NONE, ResumePolicy.GRACE_MS));
        assertEquals(GIVE_UP, ResumePolicy.decide(false, NONE, 3_600_000));
    }

    @Test public void foreignVpnGoneResumes() {
        assertEquals(RESUME, ResumePolicy.decide(true, NONE, 1));
        assertEquals(RESUME, ResumePolicy.decide(true, NONE, 3_600_000));
    }

    @Test public void foreignVpnStillThereWaits() {
        assertEquals(WAIT, ResumePolicy.decide(true, PRESENT, 3_600_000));
        assertEquals(WAIT, ResumePolicy.decide(false, PRESENT, 3_600_000));
    }

    @Test public void unknownNetworksNeverResume() {
        assertEquals(WAIT, ResumePolicy.decide(true, UNKNOWN, 3_600_000));
        assertEquals(WAIT, ResumePolicy.decide(false, UNKNOWN, 3_600_000));
    }

    @Test public void revokeTimeFromAnEarlierBootEndsOffUnlessSeen() {
        // elapsedRealtime restarted: the time since the revoke is unknown.
        assertEquals(GIVE_UP, ResumePolicy.decide(false, NONE, -5));
        assertEquals(RESUME, ResumePolicy.decide(true, NONE, -5));
    }

    // ---- next: the order apply() checks things in; prepare() only at START ----

    @Test public void switchOffComesFirst() {
        assertEquals(Step.OFF, ResumePolicy.next(false, false, true, PRESENT));
    }

    @Test public void noListBeforeAnythingElse() {
        assertEquals(Step.NO_LIST, ResumePolicy.next(true, false, false, NONE));
    }

    @Test public void runningIsOn() {
        assertEquals(Step.RUNNING, ResumePolicy.next(true, true, true, PRESENT)); // our own tunnel is the VPN
    }

    @Test public void anyVpnOrUnknownWaitsAndNeverPrepares() {
        assertEquals(Step.WAIT_VPN, ResumePolicy.next(true, true, false, PRESENT));
        assertEquals(Step.WAIT_VPN, ResumePolicy.next(true, true, false, UNKNOWN));
    }

    @Test public void onlyANetworkWithoutVpnStarts() {
        assertEquals(Step.START, ResumePolicy.next(true, true, false, NONE));
    }
}
