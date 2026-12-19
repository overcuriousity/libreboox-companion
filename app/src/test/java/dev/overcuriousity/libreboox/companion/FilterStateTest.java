package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class FilterStateTest {
    private static final class Fake implements FilterState.Store {
        JSONObject saved;
        boolean list = true;
        int writes;
        public JSONObject read() { return saved; }
        public void write(JSONObject value) { saved = value; writes++; }
        public boolean hasList() { return list; }
    }

    private static FilterState on(Fake store) throws Exception {
        FilterState s = new FilterState(store);
        s.setSwitch(true);
        s.onStarted();
        return s;
    }

    @Test public void startsOff() {
        FilterState s = new FilterState(new Fake());
        assertFalse(s.switchOn());
        assertEquals(FilterState.Kind.OFF, s.kind());
        assertFalse(s.shouldStart());
    }

    @Test public void switchIsRememberedAcrossRestarts() throws Exception {
        Fake store = new Fake();
        new FilterState(store).setSwitch(true);
        assertTrue(store.saved.getBoolean("on"));
        FilterState again = new FilterState(store);
        assertTrue(again.switchOn());
        assertTrue(again.shouldStart());
    }

    @Test public void bootWithoutStoredListStaysOff() throws Exception {
        Fake store = new Fake();
        new FilterState(store).setSwitch(true);
        store.list = false;
        FilterState afterBoot = new FilterState(store);
        assertTrue(afterBoot.switchOn());
        assertFalse(afterBoot.shouldStart());
        assertEquals(FilterState.Kind.NO_LIST, afterBoot.kind());
        assertFalse(afterBoot.onOtherVpnGone());
        assertEquals(FilterState.Kind.NO_LIST, afterBoot.kind());
    }

    @Test public void switchOnStartsThenRuns() throws Exception {
        FilterState s = new FilterState(new Fake());
        s.setSwitch(true);
        assertEquals(FilterState.Kind.STARTING, s.kind());
        s.onStarted();
        assertEquals(FilterState.Kind.ON, s.kind());
    }

    @Test public void revokedIsPausedAndResumesWhenOtherVpnGone() throws Exception {
        FilterState s = on(new Fake());
        s.onRevoked();
        assertEquals(FilterState.Kind.PAUSED_OTHER_VPN, s.kind());
        assertTrue(s.switchOn()); // paused is not off
        assertTrue(s.onOtherVpnGone());
        assertEquals(FilterState.Kind.STARTING, s.kind());
        s.onStarted();
        assertEquals(FilterState.Kind.ON, s.kind());
    }

    @Test public void resumesInAFreshProcess() throws Exception {
        // After onRevoke the service stops and the process may die; the resume job runs in a new one.
        Fake store = new Fake();
        on(store).onRevoked();
        FilterState fresh = new FilterState(store);
        assertTrue(fresh.onOtherVpnGone());
        assertEquals(FilterState.Kind.STARTING, fresh.kind());
    }

    @Test public void switchOffNeverResumes() throws Exception {
        FilterState s = on(new Fake());
        s.onRevoked();
        s.setSwitch(false);
        assertEquals(FilterState.Kind.OFF, s.kind());
        assertFalse(s.onOtherVpnGone());
        assertEquals(FilterState.Kind.OFF, s.kind());
        s.onRevoked();
        s.onStarted(); // a late report from a stopping service
        assertEquals(FilterState.Kind.OFF, s.kind());
    }

    @Test public void missingPermissionIsNotAllowed() throws Exception {
        FilterState s = new FilterState(new Fake());
        s.setSwitch(true);
        s.onPermissionMissing();
        assertEquals(FilterState.Kind.NOT_ALLOWED, s.kind());
        s.onStopped(); // the worker ending afterwards does not hide why
        assertEquals(FilterState.Kind.NOT_ALLOWED, s.kind());
        s.setSwitch(false);
        assertEquals(FilterState.Kind.OFF, s.kind());
    }

    @Test public void unexpectedStopIsShownAsOff() throws Exception {
        FilterState s = on(new Fake());
        s.onStopped();
        assertEquals(FilterState.Kind.OFF, s.kind());
        assertTrue(s.switchOn()); // the owner's choice is kept; the next start tries again
        assertTrue(s.shouldStart());
    }

    @Test public void stopWhilePausedStaysPaused() throws Exception {
        FilterState s = on(new Fake());
        s.onRevoked();
        s.onStopped();
        assertEquals(FilterState.Kind.PAUSED_OTHER_VPN, s.kind());
    }

    @Test public void endedPauseIsOff() throws Exception {
        FilterState s = on(new Fake());
        s.onRevoked();
        s.onPauseEnded();
        assertEquals(FilterState.Kind.OFF, s.kind());
        FilterState running = on(new Fake());
        running.onPauseEnded(); // only a pause ends
        assertEquals(FilterState.Kind.ON, running.kind());
    }

    @Test public void hintPendingUntilSwitchedOnOnce() throws Exception {
        Fake store = new Fake();
        FilterState s = new FilterState(store);
        assertTrue(s.hintPending());
        s.setSwitch(true);
        assertFalse(s.hintPending());
        s.setSwitch(false);
        assertFalse(s.hintPending());
        assertFalse(new FilterState(store).hintPending());
    }

    @Test public void hintCanBeDismissedWithoutSwitchingOn() throws Exception {
        Fake store = new Fake();
        FilterState s = new FilterState(store);
        s.hintDone();
        assertFalse(s.hintPending());
        assertFalse(s.switchOn());
        assertFalse(new FilterState(store).hintPending());
    }

    @Test public void unreadableStoreMeansOff() {
        FilterState.Store broken = new FilterState.Store() {
            public JSONObject read() throws Exception { throw new Exception("bad tag"); }
            public void write(JSONObject value) { }
            public boolean hasList() { return true; }
        };
        FilterState s = new FilterState(broken);
        assertFalse(s.switchOn());
        assertEquals(FilterState.Kind.OFF, s.kind());
    }

    @Test public void failedWriteKeepsTheOldSwitch() {
        FilterState.Store failing = new FilterState.Store() {
            public JSONObject read() { return null; }
            public void write(JSONObject value) throws Exception { throw new Exception("disk full"); }
            public boolean hasList() { return true; }
        };
        FilterState s = new FilterState(failing);
        assertThrows(Exception.class, () -> s.setSwitch(true));
        assertFalse(s.switchOn());
        assertEquals(FilterState.Kind.OFF, s.kind());
    }
}
