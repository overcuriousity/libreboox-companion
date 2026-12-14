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
    static List<Action> decide(ConnectionState s, int endpointChanges, boolean settingsChanged, boolean serverReachable) {
        List<Action> out = new ArrayList<>();
        if (s.canResume) { out.add(Action.RESUME_CONNECTION); return out; }
        if (s.screen != ConnectionState.Screen.CONNECTED || !s.hasAccess || !serverReachable) return out;
        // The update also saves new settings (the owner's time server or check address).
        if (endpointChanges > 0 || settingsChanged) out.add(Action.UPDATE_ENDPOINTS);
        out.add(Action.SYNC_SETTINGS);
        return out;
    }

    /** Whether the server's profile carries other settings than the stored one; none in the reply: no. */
    static boolean settingsChanged(org.json.JSONObject stored, org.json.JSONObject next) {
        org.json.JSONObject n = next == null ? null : next.optJSONObject("settings");
        if (n == null) return false;
        org.json.JSONObject o = stored == null ? null : stored.optJSONObject("settings");
        try {
            return o == null || !NativeConfig.canonical(o).equals(NativeConfig.canonical(n));
        } catch (org.json.JSONException e) {
            return true;
        }
    }
}
