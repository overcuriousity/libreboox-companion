package dev.overcuriousity.libreboox.companion;

import java.util.ArrayList;
import java.util.List;

/** What the companion does by itself on each refresh, in order. Replaces the old buttons. */
final class AutoActions {
    enum Action { RESUME_CONNECTION, UPDATE_ENDPOINTS, SYNC_SETTINGS }

    private AutoActions() {}

    /**
     * An interrupted connection is finished first and alone. A connected tablet takes the server's
     * endpoint changes, then libreboox's settings, but only when the server answered: an
     * unreachable server changes nothing on the tablet.
     */
    static List<Action> decide(ConnectionState s, int endpointChanges, boolean serverReachable) {
        List<Action> out = new ArrayList<>();
        if (s.canResume) { out.add(Action.RESUME_CONNECTION); return out; }
        if (s.screen != ConnectionState.Screen.CONNECTED || !s.hasAccess || !serverReachable) return out;
        if (endpointChanges > 0) out.add(Action.UPDATE_ENDPOINTS);
        out.add(Action.SYNC_SETTINGS);
        return out;
    }
}
