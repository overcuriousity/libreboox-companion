package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;

/** A read-only presentation policy. Never infer live connection health from a journal alone. */
final class ConnectionState {
    enum Screen { SETUP, ENROLLED, CONNECTED, SUSPENDED, ATTENTION }
    final JSONObject snapshot;
    final Screen screen;
    final boolean canRestore, canResume, canSuspend, canEndSuspension, suspendPending, resumeInterrupted, hasAccess, notesEnabled, readerEnabled;
    final String server;

    /**
     * Nothing of a connection is left on the tablet: never connected, or Unenroll finished.
     * needs_signin is an Unenroll that restored the BOOX settings and account cache but could not
     * sign the previous BOOX account back in; nothing of libreboox remains, so it counts as done.
     */
    static boolean unenrolled(String phase) {
        return phase == null || "not_configured".equals(phase) || "restored".equals(phase) || "needs_signin".equals(phase);
    }

    ConnectionState(JSONObject s) {
        snapshot = s;
        server = s.optString("serverURL");
        String phase = s.optString("phase", "not_configured");
        // A finished suspension is already on the previous server; only resuming or ending it remain.
        canEndSuspension = "suspended".equals(phase);
        canRestore = s.optBoolean("hasBaseline") && !unenrolled(phase) && !canEndSuspension;
        canSuspend = Suspension.canSuspend(s);
        suspendPending = s.optBoolean("suspendPending");
        resumeInterrupted = s.optBoolean("resumeInterrupted");
        canResume = ConnectionRecovery.canResume(s);
        hasAccess = s.optBoolean("allFilesAccess");
        JSONObject flags = s.optJSONObject("flags");
        notesEnabled = flags != null && "true".equals(flags.optString("notes"));
        readerEnabled = flags != null && "true".equals(flags.optString("reader"));
        boolean settled = unenrolled(phase);
        if (!s.optBoolean("available") || s.optBoolean("endpointInterrupted")) screen = Screen.ATTENTION;
        else if ("active".equals(phase) && s.optBoolean("identityMatches") && s.optBoolean("configurationMatches")) screen = Screen.CONNECTED;
        else if (canEndSuspension && s.optBoolean("hasProfile")) screen = Screen.SUSPENDED;
        else if (!settled) screen = Screen.ATTENTION;
        else screen = s.optBoolean("enrollmentReady") ? Screen.ENROLLED : Screen.SETUP;
    }

    boolean canEnable() { return screen == Screen.CONNECTED && hasAccess && (!notesEnabled || !readerEnabled); }
}
