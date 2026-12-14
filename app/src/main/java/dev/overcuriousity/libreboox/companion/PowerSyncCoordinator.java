package dev.overcuriousity.libreboox.companion;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Process-owned work and results. Activities observe; no worker captures an Activity. */
final class PowerSyncCoordinator {
    interface Observer { void changed(); }
    interface Task { void run() throws Exception; }
    static final class Prompt {
        final String kind;
        final Object data;
        Prompt(String kind, Object data) { this.kind = kind; this.data = data; }
    }
    // Only the application context is retained; Activities detach their observer in onStop.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static PowerSyncCoordinator instance;
    static synchronized PowerSyncCoordinator get(Context context) {
        if (instance == null) instance = new PowerSyncCoordinator(context.getApplicationContext());
        return instance;
    }
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService checks = Executors.newSingleThreadExecutor();
    private final SingleOperation operation = new SingleOperation(worker, r -> main.post(r));
    private final TransitionController controller;
    private Observer observer;
    ConnectionState connection;
    String message = "", statusError = "", endpointError = "";
    int progressResource;
    private String locale = "";
    String pendingServer = "", draftServer = "", draftCode = "";
    boolean hasDraft, needsFreshCode, checking, usbDebuggingStillOn;
    int endpointChanges;
    private long lastCheck = -1, generation;
    private Prompt prompt;

    private PowerSyncCoordinator(Context context) {
        this.context = context;
        controller = new TransitionController(context);
        controller.progress = resource -> main.post(() -> { progressResource = resource; changed(); });
    }
    void localeChanged(String languageTags) {
        if (!locale.equals(languageTags)) {
            locale = languageTags;
            message = ""; statusError = ""; endpointError = "";
        }
    }
    void observe(Observer next) { observer = next; changed(); }
    void detach(Observer previous) { if (observer == previous) observer = null; }
    boolean busy() { return operation.busy(); }
    private String text(int id) { return context.getString(id); }
    private void changed() { if (observer != null) observer.changed(); }
    Prompt takePrompt() { Prompt result = prompt; prompt = null; return result; }
    void retainPrompt(Prompt value) { if (prompt == null) prompt = value; }
    void showMessage(String value) { message = value; changed(); }

    private void readStatus() {
        try { connection = new ConnectionState(controller.status()); statusError = ""; }
        catch (Exception e) {
            statusError = error(e);
            try { connection = new ConnectionState(controller.localStatus()); }
            catch (Exception ignored) { connection = new ConnectionState(new JSONObject()); }
        }
        try {
            JSONObject pending = controller.state.read("pending-setup");
            hasDraft = pending != null && "draft".equals(pending.optString("stage"));
            needsFreshCode = pending != null && !hasDraft && connection.screen != ConnectionState.Screen.ENROLLED;
            pendingServer = pending == null ? "" : pending.optString("server");
        } catch (Exception e) { statusError = error(e); hasDraft = false; needsFreshCode = false; }
        try { usbDebuggingStillOn = UsbDebugging.stillOn(UsbDebuggingSwitch.device(context, controller.state)); }
        catch (Exception e) { usbDebuggingStillOn = false; }
    }
    private void run(int progressId, Task task, boolean checkAfter) {
        if (busy()) return;
        generation++;
        progressResource = progressId;
        operation.start(() -> {
            try { task.run(); } finally { readStatus(); }
        }, failure -> {
            if (failure != null) { prompt = null; message = error(failure); }
            progressResource = 0;
            if (connection == null || connection.screen != ConnectionState.Screen.CONNECTED) endpointChanges = 0;
            changed();
            if (checkAfter && observer != null) checkEndpoints(false);
        });
        changed();
    }
    void refresh() {
        run(R.string.progress_checking, () -> {}, true);
    }
    void prepare(String server, String code) {
        run(R.string.progress_checking, () -> {
            ConflictCheck.require(context.getPackageManager());
            controller.nativeIO.requireKsyncAvailable();
            ConnectionState current = new ConnectionState(controller.status());
            if (current.screen != ConnectionState.Screen.SETUP) throw new UserError(R.string.error_connection_changed);
            String base = SafeURL.base(server);
            EndpointProfile.requireOwnServer(base);
            String secret = code.trim();
            if (secret.isEmpty()) throw new UserError(R.string.error_enter_code);
            controller.state.write("pending-setup", new JSONObject().put("stage", "draft").put("server", base).put("code", secret));
            prompt = new Prompt(Environment.isExternalStorageManager() ? "connect" : "permission", base);
            message = "";
        }, false);
    }
    void continueSetup() {
        run(R.string.progress_checking, () -> {
            ConnectionState current = new ConnectionState(controller.status());
            if (current.screen != ConnectionState.Screen.SETUP && current.screen != ConnectionState.Screen.ENROLLED) throw new UserError(R.string.error_connection_changed);
            JSONObject pending = controller.state.read("pending-setup");
            String target = current.screen == ConnectionState.Screen.ENROLLED ? current.server : pending == null ? "" : pending.optString("server");
            if (target.isEmpty()) throw new UserError(R.string.error_enter_code);
            prompt = new Prompt(Environment.isExternalStorageManager() ? "connect" : "permission", target);
        }, false);
    }
    void permissionReturned() {
        run(R.string.progress_checking, () -> {
            if (!Environment.isExternalStorageManager()) return;
            ConnectionState current = new ConnectionState(controller.status());
            JSONObject pending = controller.state.read("pending-setup");
            if (current.screen == ConnectionState.Screen.ENROLLED) prompt = new Prompt("connect", current.server);
            else if (current.screen == ConnectionState.Screen.SETUP && pending != null && "draft".equals(pending.optString("stage"))) {
                prompt = new Prompt("connect", pending.getString("server"));
            }
        }, true);
    }
    void cancelSetup() {
        run(R.string.progress_checking, () -> { controller.state.delete("pending-setup"); message = ""; }, false);
    }
    void changeSetup() {
        run(R.string.progress_checking, () -> {
            ConnectionState current = new ConnectionState(controller.status());
            if (current.screen != ConnectionState.Screen.SETUP && current.screen != ConnectionState.Screen.ENROLLED) throw new UserError(R.string.error_connection_changed);
            controller.state.delete("pending-setup");
            controller.state.delete("profile");
            message = "";
        }, false);
    }
    void connect() {
        run(R.string.progress_enrolling, () -> {
            ConflictCheck.require(context.getPackageManager());
            if (!Environment.isExternalStorageManager()) throw new UserError(R.string.error_grant_all_files_access_before_configuring_or);
            SetupFlow flow = new SetupFlow(new SetupFlow.Store() {
                public JSONObject pending() throws Exception { return controller.state.read("pending-setup"); }
                public void save(JSONObject value) throws Exception { controller.state.write("pending-setup", value); }
                public void clear() { controller.state.delete("pending-setup"); }
            }, new SetupFlow.Connection() {
                public boolean enrolled() throws Exception { return new ConnectionState(controller.status()).screen == ConnectionState.Screen.ENROLLED; }
                public void enroll(String server, String code) throws Exception { controller.enroll(server, code); }
                public void connect() throws Exception { controller.connect(); }
            });
            try { flow.confirm(); } catch (SetupFlow.FreshCodeRequired e) { throw new UserError(R.string.error_fresh_code); }
            message = text(R.string.connection_complete);
        }, true);
    }
    /**
     * The USB installer's enroll and connect (no confirmation dialog), on the same single operation as
     * every other change. Callable from a binder thread; false when another operation is running.
     */
    boolean provision(String base, String code, Provisioning.Done done) {
        boolean started = operation.start(() -> {
            try {
                controller.enrollProvisioned(base, code);
                message = context.getString(R.string.provisioned_connected, base.substring("https://".length()));
            } finally { readStatus(); }
        }, failure -> {
            if (failure != null) { prompt = null; message = error(failure); }
            progressResource = 0;
            changed();
            done.finish(failure);
        });
        if (started) main.post(() -> { generation++; progressResource = R.string.progress_enrolling; changed(); });
        return started;
    }
    void resumeConnection() {
        run(R.string.progress_connecting, () -> {
            controller.resumeConnection();
            message = text(R.string.connection_complete);
        }, true);
    }
    void enableSync() { run(R.string.progress_enabling, () -> { controller.enableSync(); message = text(R.string.sync_enabled); }, false); }
    void restore() {
        run(R.string.progress_restoring, () -> {
            controller.restore(); controller.state.delete("pending-setup");
            // An interrupted suspension finished here is still a suspension.
            JSONObject journal = controller.state.read("transition");
            message = text(journal != null && "suspended".equals(journal.optString("phase")) ? R.string.suspend_complete : R.string.restore_complete) + revokeNotice(journal);
        }, false);
    }
    void suspend() {
        run(R.string.progress_restoring, () -> {
            controller.suspend(); controller.state.delete("pending-setup");
            message = text(R.string.suspend_complete);
        }, false);
    }
    void resumeFromSuspension() {
        run(R.string.progress_connecting, () -> {
            boolean observed = controller.resumeFromSuspension();
            message = text(observed ? R.string.resume_complete_sync_observed : R.string.connection_complete);
        }, true);
    }
    void endSuspension() {
        run(R.string.progress_checking, () -> { controller.endSuspension(); message = text(R.string.suspension_ended) + revokeNotice(controller.state.read("transition")); }, false);
    }
    // Return never fails on the server; a revoke it could not confirm is still said out loud.
    private String revokeNotice(JSONObject journal) { return TransitionController.revokeFailed(journal) ? "\n\n" + text(R.string.revoke_failed) : ""; }
    void restartLibrarySync() {
        run(R.string.status_working, () -> { controller.restartLibrarySync(); message = text(R.string.library_restart_sent); }, false);
    }
    void checkEndpoints(boolean manual) {
        if (busy() || checking || connection == null || connection.screen != ConnectionState.Screen.CONNECTED || !connection.hasAccess) return;
        long now = SystemClock.elapsedRealtime();
        if (!manual && lastCheck >= 0 && now - lastCheck < 15 * 60 * 1000L) return;
        lastCheck = now; checking = true; endpointError = "";
        long version = generation;
        changed();
        // Read-only and independent: an unreachable server cannot delay offline restoration.
        checks.execute(() -> {
            int count = 0; String failure = "";
            try { count = controller.endpointPlan().getJSONArray("changes").length(); }
            catch (Exception e) { failure = error(e); }
            int result = count; String problem = failure;
            main.post(() -> {
                checking = false;
                if (version == generation && !busy() && connection != null && connection.screen == ConnectionState.Screen.CONNECTED) {
                    endpointChanges = result; endpointError = problem;
                    if (manual) message = problem.isEmpty() ? text(result == 0 ? R.string.endpoints_current : R.string.update_available) : problem;
                }
                if (version != generation) lastCheck = -1;
                changed();
            });
        });
    }
    void updateEndpoints() {
        run(R.string.progress_updating, () -> { message = controller.applyEndpointUpdate(); endpointChanges = 0; }, false);
    }
    /** libreboox's judged rows from the last Check connections; null before one. */
    org.json.JSONArray connectionRows;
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
            org.json.JSONArray keys = reference.optJSONArray("settings");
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
            message = "";
        }, false);
    }
    void recoveryStatus() {
        run(R.string.progress_checking_server, () -> { message = controller.recoveryStatus().optString("summary", text(R.string.recovery_status_default)); }, false);
    }
    private String error(Exception e) {
        Throwable cause = e;
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof UserError) return ((UserError)cause).text(context);
        }
        return text(R.string.operation_failed);
    }
}
