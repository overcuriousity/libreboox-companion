package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectionStateTest {
    private JSONObject active() throws Exception {
        return new JSONObject().put("available", true).put("phase", "active").put("hasBaseline", true)
            .put("identityMatches", true).put("configurationMatches", true).put("allFilesAccess", true)
            .put("flags", new JSONObject().put("notes", "true").put("reader", "true"));
    }
    @Test public void existingInstallationOpensConnectedWithoutMigration() throws Exception {
        ConnectionState state = new ConnectionState(active());
        assertEquals(ConnectionState.Screen.CONNECTED, state.screen);
        assertFalse(state.canEnable()); assertTrue(state.canRestore);
    }
    @Test public void journalAloneDoesNotProveConnection() throws Exception {
        for (String key : new String[]{"available", "identityMatches", "configurationMatches"}) {
            ConnectionState state = new ConnectionState(active().put(key, false));
            assertEquals(key, ConnectionState.Screen.ATTENTION, state.screen);
            assertFalse(state.canEnable()); assertTrue(state.canRestore);
        }
    }
    @Test public void interruptionRequiresRecoveryEvenWithMatchingLiveAccount() throws Exception {
        for (String phase : new String[]{"prepared", "login_requested", "authenticated", "enable_requested", "failed", "restore_requested"}) {
            ConnectionState state = new ConnectionState(active().put("phase", phase));
            assertEquals(phase, ConnectionState.Screen.ATTENTION, state.screen);
            assertTrue(state.canRestore); assertFalse(state.canEnable());
        }
        assertEquals(ConnectionState.Screen.ATTENTION, new ConnectionState(active().put("endpointInterrupted", true)).screen);
    }
    @Test public void pausedFlagsAreReadOnlyAndOfferExplicitEnable() throws Exception {
        JSONObject snapshot = active().put("flags", new JSONObject().put("notes", "false").put("reader", "true"));
        String before = snapshot.toString();
        ConnectionState state = new ConnectionState(snapshot);
        assertEquals(ConnectionState.Screen.CONNECTED, state.screen);
        assertTrue(state.canEnable()); assertFalse(state.notesEnabled); assertTrue(state.readerEnabled);
        assertEquals(before, snapshot.toString());
        assertFalse(new ConnectionState(snapshot.put("allFilesAccess", false)).canEnable());
    }
    @Test public void restoredProfileDoesNotOfferReusingOldEnrollment() throws Exception {
        JSONObject snapshot = active().put("phase", "restored").put("enrollmentReady", false);
        ConnectionState state = new ConnectionState(snapshot);
        assertEquals(ConnectionState.Screen.SETUP, state.screen); assertFalse(state.canRestore);
        assertEquals(ConnectionState.Screen.ENROLLED, new ConnectionState(snapshot.put("enrollmentReady", true)).screen);
    }
    @Test public void unenrollThatCouldNotSignBackInIsUnenrolled() throws Exception {
        // needs_signin: BOOX settings restored, the previous BOOX account not signed back in.
        ConnectionState state = new ConnectionState(active().put("phase", "needs_signin").put("hasProfile", true).put("enrollmentReady", false));
        assertEquals(ConnectionState.Screen.SETUP, state.screen);
        assertFalse(state.canRestore); assertFalse(state.canEndSuspension); assertFalse(state.canResume);
    }
    @Test public void onlyFinishedUnenrollsAndNeverConnectedCountAsUnenrolled() {
        for (String phase : new String[]{null, "not_configured", "restored", "needs_signin"})
            assertTrue(String.valueOf(phase), ConnectionState.unenrolled(phase));
        for (String phase : new String[]{"prepared", "pause_requested", "paused", "configure_requested", "configured", "refresh_requested",
                "refreshed", "switch_requested", "switched", "catalog_restore_requested", "login_requested", "authenticated",
                "enable_requested", "active", "failed", "restore_requested", "suspended", "unknown", ""})
            assertFalse(phase, ConnectionState.unenrolled(phase));
    }
    @Test public void unenrollOutcomeMessageIsTruthful() throws Exception {
        assertEquals(R.string.unenrolled_needs_signin, Coordinator.unenrolledMessage(new JSONObject().put("phase", "needs_signin")));
        assertEquals(R.string.restore_complete, Coordinator.unenrolledMessage(new JSONObject().put("phase", "restored")));
        assertEquals(R.string.restore_complete, Coordinator.unenrolledMessage(null));
    }
    @Test public void initialEnrollmentCanContinueWithNoBaseline() throws Exception {
        JSONObject snapshot = new JSONObject().put("available", true).put("phase", "not_configured");
        assertEquals(ConnectionState.Screen.SETUP, new ConnectionState(snapshot).screen);
        assertEquals(ConnectionState.Screen.ENROLLED, new ConnectionState(snapshot.put("enrollmentReady", true)).screen);
    }
    @Test public void unknownFlagsNeverAppearEnabled() throws Exception {
        ConnectionState state = new ConnectionState(active().put("flags", new JSONObject()));
        assertFalse(state.notesEnabled); assertFalse(state.readerEnabled);
    }
    @Test public void suspensionHasItsOwnScreenAndNoSecondReturn() throws Exception {
        JSONObject snapshot = new JSONObject().put("available", true).put("phase", "suspended").put("hasBaseline", true)
            .put("hasProfile", true).put("allFilesAccess", true);
        ConnectionState state = new ConnectionState(snapshot);
        assertEquals(ConnectionState.Screen.SUSPENDED, state.screen);
        assertFalse(state.canRestore); assertTrue(state.canEndSuspension); assertFalse(state.canSuspend); assertFalse(state.canEnable());
        // Without the saved enrollment there is nothing to resume, only to end.
        ConnectionState orphan = new ConnectionState(snapshot.put("hasProfile", false));
        assertEquals(ConnectionState.Screen.ATTENTION, orphan.screen);
        assertFalse(orphan.canRestore); assertTrue(orphan.canEndSuspension);
        assertEquals(ConnectionState.Screen.ATTENTION, new ConnectionState(snapshot.put("hasProfile", true).put("available", false)).screen);
    }
    @Test public void interruptedSuspensionNeedsAttentionAndCanFinish() throws Exception {
        ConnectionState state = new ConnectionState(active().put("phase", "restore_requested").put("suspendPending", true));
        assertEquals(ConnectionState.Screen.ATTENTION, state.screen);
        assertTrue(state.canRestore); assertTrue(state.suspendPending); assertFalse(state.canEndSuspension);
    }
    @Test public void connectedOffersSuspendOnlyWithSavedEnrollment() throws Exception {
        assertTrue(new ConnectionState(active().put("hasProfile", true)).canSuspend);
        assertFalse(new ConnectionState(active()).canSuspend);
    }
}
