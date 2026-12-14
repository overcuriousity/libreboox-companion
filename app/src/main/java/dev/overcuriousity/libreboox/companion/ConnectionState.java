package dev.overcuriousity.libreboox.companion;

import org.json.JSONObject;

/** A read-only presentation policy. Never infer live connection health from a journal alone. */
final class ConnectionState {
    enum Screen { SETUP, ENROLLED, CONNECTED, SUSPENDED, ATTENTION }
    final JSONObject snapshot;
    final Screen screen;
    final boolean canRestore, canResume, canSuspend, canEndSuspension, suspendPending, resumeInterrupted, hasAccess, notesEnabled, readerEnabled;
    final String server;
    /** Settings that read back other than libreboox's values, by key (spec 6.1: Attention, key named). */
    final java.util.List<String> settingsAttention;

    ConnectionState(JSONObject s) {
        snapshot = s;
        server = s.optString("serverURL");
        java.util.List<String> differing = new java.util.ArrayList<>();
        JSONObject settings = s.optJSONObject("settings");
        org.json.JSONArray d = settings == null ? null : settings.optJSONArray("differing");
        for (int i = 0; d != null && i < d.length(); i++) differing.add(d.optString(i));
        settingsAttention = java.util.List.copyOf(differing);
        String phase = s.optString("phase", "not_configured");
        // A finished suspension is already on the previous server; only resuming or ending it remain.
        canEndSuspension = "suspended".equals(phase);
        // A settings restore that failed at Unenroll keeps Unenroll offered, to try it again.
        canRestore = s.optBoolean("hasBaseline") && (!"restored".equals(phase) || s.optBoolean("settingsRestoreFailed")) && !canEndSuspension;
        canSuspend = Suspension.canSuspend(s);
        suspendPending = s.optBoolean("suspendPending");
        resumeInterrupted = s.optBoolean("resumeInterrupted");
        canResume = ConnectionRecovery.canResume(s);
        hasAccess = s.optBoolean("allFilesAccess");
        JSONObject flags = s.optJSONObject("flags");
        notesEnabled = flags != null && "true".equals(flags.optString("notes"));
        readerEnabled = flags != null && "true".equals(flags.optString("reader"));
        boolean settled = "not_configured".equals(phase) || "restored".equals(phase);
        if (!s.optBoolean("available") || s.optBoolean("endpointInterrupted")) screen = Screen.ATTENTION;
        else if ("active".equals(phase) && s.optBoolean("identityMatches") && s.optBoolean("configurationMatches")) screen = Screen.CONNECTED;
        else if (canEndSuspension && s.optBoolean("hasProfile")) screen = Screen.SUSPENDED;
        else if (!settled) screen = Screen.ATTENTION;
        else screen = s.optBoolean("enrollmentReady") ? Screen.ENROLLED : Screen.SETUP;
    }

    boolean canEnable() { return screen == Screen.CONNECTED && hasAccess && (!notesEnabled || !readerEnabled); }
}
