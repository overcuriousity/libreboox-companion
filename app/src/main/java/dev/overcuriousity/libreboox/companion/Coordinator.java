package dev.overcuriousity.libreboox.companion;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Process-owned work and results. Activities observe; no worker captures an Activity. */
final class Coordinator {
    interface Observer { void changed(); }
    interface Task { void run() throws Exception; }
    // Only the application context is retained; Activities detach their observer in onStop.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static Coordinator instance;
    static synchronized Coordinator get(Context context) {
        if (instance == null) instance = new Coordinator(context.getApplicationContext());
        return instance;
    }
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SingleOperation operation;
    final TransitionController controller;
    private Observer observer;
    ConnectionState connection;
    String message = "", statusError = "", endpointError = "";
    int progressResource;
    UsbDebugging.Notice usbDebugging = UsbDebugging.Notice.NONE;
    /** libreboox answered 401 to this tablet's token: it was removed there. Cleared by a later success. */
    boolean serverForgot;
    private String locale = "";
    /** A provision failure, kept until the app shows it: the setup page sends the owner here to read it. */
    private static final String LAST_FAILURE = "last-failure";
    private volatile boolean failureKept;
    /** libreboox's judged rows from the last Check connections; null before one. */
    JSONArray connectionRows;
    /** The notes app's count at the last open or Check connections; null when it could not be read. */
    volatile NoteCount notes;
    volatile boolean notesCounted;

    private Coordinator(Context context) {
        this.context = context;
        ExecutorService worker = Executors.newSingleThreadExecutor();
        operation = new SingleOperation(worker, r -> main.post(r));
        controller = new TransitionController(context);
        controller.progress = resource -> main.post(() -> { progressResource = resource; changed(); });
        // USB Undo and its setup record are gone (0.3.0): drop a copy an older setup left here.
        controller.state.delete("setup-record");
        try {
            JSONObject failure = controller.state.read(LAST_FAILURE);
            if (failure != null) { message = failure.optString("message"); failureKept = true; }
        } catch (Exception ignored) { }
    }
    /**
     * Texts are resolved when made, so a language change drops them. The first open only records the
     * language: a failure from before it (the USB setup's) must still be shown.
     */
    void localeChanged(String languageTags) {
        if (locale.isEmpty()) { locale = languageTags; return; }
        if (!locale.equals(languageTags)) { locale = languageTags; message = ""; statusError = ""; endpointError = ""; }
    }
    /** The activity showed the message: a kept provision failure has done its job. */
    void messageShown() {
        if (failureKept && !message.isEmpty()) { failureKept = false; controller.state.delete(LAST_FAILURE); }
    }
    void observe(Observer next) { observer = next; changed(); }
    void detach(Observer previous) { if (observer == previous) observer = null; }
    boolean busy() { return operation.busy(); }
    private String text(int id) { return context.getString(id); }
    private void changed() { if (observer != null) observer.changed(); }
    void showMessage(String value) { message = value; changed(); }

    private void readStatus() {
        try { connection = new ConnectionState(controller.status()); statusError = ""; }
        catch (Exception e) {
            statusError = error(e);
            try { connection = new ConnectionState(controller.localStatus()); }
            catch (Exception ignored) { connection = new ConnectionState(new JSONObject()); }
        }
        try { usbDebugging = UsbDebugging.notice(UsbDebuggingSwitch.device(context, controller.state)); }
        catch (Exception e) { usbDebugging = UsbDebugging.Notice.NONE; }
    }
    private void run(int progressId, Task task) {
        if (busy()) return;
        progressResource = progressId;
        operation.start(() -> {
            try { task.run(); } finally { readStatus(); }
        }, failure -> {
            if (failure != null) message = error(failure);
            if (ServerClient.forgotten(failure)) serverForgot = true;
            progressResource = 0;
            changed();
        });
        changed();
    }
    /**
     * Reads the status, then does what AutoActions decides: finish an interrupted connection, take
     * the server's endpoint changes. Runs on every open of the app.
     */
    void refresh() {
        run(R.string.progress_checking, () -> {
            readStatus();
            ConnectionState s = connection;
            int changes = 0; boolean reachable = false;
            if (s.screen == ConnectionState.Screen.CONNECTED && s.hasAccess) {
                try {
                    org.json.JSONObject plan = controller.endpointPlan();
                    changes = plan.getJSONArray("changes").length();
                    reachable = true; endpointError = ""; serverForgot = false;
                }
                catch (Exception e) { endpointError = error(e); serverForgot = ServerClient.forgotten(e); }
            }
            countNotes(reachable);
            for (AutoActions.Action a : AutoActions.decide(s, changes, reachable)) {
                switch (a) {
                    case RESUME_CONNECTION -> { controller.resumeConnection(); message = text(R.string.connection_complete); }
                    case UPDATE_ENDPOINTS -> message = controller.applyEndpointUpdate();
                }
            }
        });
    }
    /**
     * The USB installer's enroll and connect, on the same single operation as every other change.
     * Callable from a binder thread; false when another operation is running.
     */
    boolean provision(String base, String code, Provisioning.Done done) {
        boolean started = operation.start(() -> {
            try {
                controller.enrollProvisioned(base, code);
                message = context.getString(R.string.provisioned_connected, base.substring("https://".length()));
                serverForgot = false;
                failureKept = false; controller.state.delete(LAST_FAILURE);
            } finally { readStatus(); }
        }, failure -> {
            if (failure != null) {
                message = error(failure);
                // The process may end before the owner opens the app (a restart, low memory).
                try { controller.state.write(LAST_FAILURE, new JSONObject().put("message", message)); failureKept = true; }
                catch (Exception ignored) { }
            }
            progressResource = 0;
            changed();
            done.finish(failure);
        });
        if (started) main.post(() -> { progressResource = R.string.progress_enrolling; changed(); });
        return started;
    }
    /** Unenroll: the previous server and account back, then the server forgets the tablet. */
    void unenroll() {
        run(R.string.progress_restoring, () -> {
            controller.restore();
            JSONObject journal = controller.state.read("transition");
            serverForgot = false;
            message = text(unenrolledMessage(journal)) + revokeNotice(journal);
        });
    }
    /** needs_signin: BOOX settings are back, the previous BOOX account is not signed in again. */
    static int unenrolledMessage(JSONObject journal) {
        return journal != null && "needs_signin".equals(journal.optString("phase")) ? R.string.unenrolled_needs_signin : R.string.restore_complete;
    }
    private String revokeNotice(JSONObject journal) { return TransitionController.revokeFailed(journal) ? "\n\n" + text(R.string.revoke_failed) : ""; }
    /**
     * Measures the hosts and settings libreboox's reference names (DNS lookup and a TCP connect,
     * nothing sent), with the cluster entry the tablet uses, and sends the facts to libreboox.
     */
    void checkConnections() {
        run(R.string.progress_checking_connections, () -> {
            JSONObject profile = controller.state.read("profile");
            String base = profile == null ? "" : profile.optString("serverURL");
            String token = profile == null ? "" : profile.optString("companionToken");
            if (base.isEmpty() || token.isEmpty()) throw new UserError(R.string.error_enroll_this_device_first);
            JSONObject reference = ServerClient.reference(base, token);
            JSONObject cluster;
            try { cluster = ConnectionProbe.flatCluster(controller.nativeIO.read(NativeBridge.CLUSTER)); }
            catch (Exception e) { cluster = null; }
            java.util.Map<String, String> settings = new java.util.HashMap<>();
            JSONArray keys = reference.optJSONArray("settings");
            for (int i = 0; keys != null && i < keys.length(); i++) {
                String key = keys.optString(i, "");
                if (!key.matches("[a-z_]{1,64}")) continue;
                try {
                    String value = android.provider.Settings.Global.getString(context.getContentResolver(), key);
                    if (value != null) settings.put(key, value.length() > 500 ? value.substring(0, 500) : value);
                } catch (SecurityException e) { settings.put(key, "?unreadable"); }
            }
            String host = java.net.URI.create(base).getHost();
            JSONObject report = ConnectionProbe.measure(reference, host, cluster, settings, System.currentTimeMillis(),
                ConnectionProbe.SYSTEM_RESOLVER, ConnectionProbe.SOCKET);
            connectionRows = ServerClient.probe(base, token, report).getJSONArray("rows");
            countNotes(true);
            message = "";
        });
    }
    /**
     * Counts the notebooks on the tablet and, when {@code send}, gives libreboox the numbers. Best
     * effort: an older libreboox without the route, or any failure, changes nothing shown.
     */
    private void countNotes(boolean send) {
        notes = NoteCount.read(context.getContentResolver());
        notesCounted = true;
        if (!send) return;
        try {
            JSONObject profile = controller.state.read("profile");
            String base = profile == null ? "" : profile.optString("serverURL");
            String token = profile == null ? "" : profile.optString("companionToken");
            if (!base.isEmpty() && !token.isEmpty()) ServerClient.notes(base, token, NoteCount.body(notes, System.currentTimeMillis()));
        } catch (Exception ignored) { }
    }
    /** The block list as shown on Check connections; null before it was loaded. */
    java.util.List<String> blockHosts;
    /** Loads libreboox's block list; read-only, nothing changes on the tablet. */
    void loadBlockList() {
        run(R.string.progress_checking_server, () -> {
            JSONObject profile = controller.state.read("profile");
            String base = profile == null ? "" : profile.optString("serverURL");
            String token = profile == null ? "" : profile.optString("companionToken");
            if (base.isEmpty() || token.isEmpty()) throw new UserError(R.string.error_enroll_this_device_first);
            blockHosts = BlockList.parse(ServerClient.blocklist(base));
        });
    }
    private String error(Exception e) {
        Throwable cause = e;
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof UserError) return ((UserError) cause).text(context);
        }
        return text(R.string.operation_failed);
    }
}
