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
    boolean usbDebuggingStillOn;
    private String locale = "";
    /** libreboox's judged rows from the last Check connections; null before one. */
    JSONArray connectionRows;

    private Coordinator(Context context) {
        this.context = context;
        ExecutorService worker = Executors.newSingleThreadExecutor();
        operation = new SingleOperation(worker, r -> main.post(r));
        controller = new TransitionController(context);
        controller.progress = resource -> main.post(() -> { progressResource = resource; changed(); });
        // USB Undo and its setup record are gone (0.3.0): drop a copy an older setup left here.
        controller.state.delete("setup-record");
    }
    void localeChanged(String languageTags) {
        if (!locale.equals(languageTags)) { locale = languageTags; message = ""; statusError = ""; endpointError = ""; }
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
        try { usbDebuggingStillOn = UsbDebugging.stillOn(UsbDebuggingSwitch.device(context, controller.state)); }
        catch (Exception e) { usbDebuggingStillOn = false; }
    }
    private void run(int progressId, Task task) {
        if (busy()) return;
        progressResource = progressId;
        operation.start(() -> {
            try { task.run(); } finally { readStatus(); }
        }, failure -> {
            if (failure != null) message = error(failure);
            progressResource = 0;
            changed();
        });
        changed();
    }
    /**
     * Reads the status, then does what AutoActions decides: finish an interrupted connection, take
     * the server's endpoint changes, apply libreboox's settings. Runs on every open of the app.
     */
    void refresh() {
        run(R.string.progress_checking, () -> {
            readStatus();
            ConnectionState s = connection;
            int changes = 0; boolean settingsChanged = false, reachable = false;
            if (s.screen == ConnectionState.Screen.CONNECTED && s.hasAccess) {
                try {
                    org.json.JSONObject plan = controller.endpointPlan();
                    changes = plan.getJSONArray("changes").length();
                    settingsChanged = AutoActions.settingsChanged(controller.storedProfile(), plan.optJSONObject("profile"));
                    reachable = true; endpointError = "";
                }
                catch (Exception e) { endpointError = error(e); }
            }
            for (AutoActions.Action a : AutoActions.decide(s, changes, settingsChanged, reachable)) {
                switch (a) {
                    case RESUME_CONNECTION -> { controller.resumeConnection(); message = text(R.string.connection_complete); }
                    case UPDATE_ENDPOINTS -> message = controller.applyEndpointUpdate();
                    case SYNC_SETTINGS -> controller.syncSettings();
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
            } finally { readStatus(); }
        }, failure -> {
            if (failure != null) message = error(failure);
            progressResource = 0;
            changed();
            done.finish(failure);
        });
        if (started) main.post(() -> { progressResource = R.string.progress_enrolling; changed(); });
        return started;
    }
    /** Unenroll: the previous server, account and settings back, then the server forgets the tablet. */
    void unenroll() {
        run(R.string.progress_restoring, () -> {
            controller.restore();
            JSONObject journal = controller.state.read("transition");
            message = text(R.string.restore_complete) + revokeNotice(journal) + settingsNotice(journal);
        });
    }
    private String revokeNotice(JSONObject journal) { return TransitionController.revokeFailed(journal) ? "\n\n" + text(R.string.revoke_failed) : ""; }
    private String settingsNotice(JSONObject journal) { return journal != null && "failed".equals(journal.optString("settingsRestore")) ? "\n\n" + text(R.string.settings_restore_failed) : ""; }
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
            message = "";
        });
    }
    /** The block list as shown on Check connections; null before it was loaded. */
    java.util.List<String> blockHosts;
    /** Whether the time and connectivity-check hosts were left out of blockHosts. */
    boolean blockHidesSettingHosts;
    /** Loads libreboox's block list and its setting hosts; read-only, nothing changes on the tablet. */
    void loadBlockList() {
        run(R.string.progress_checking_server, () -> {
            JSONObject profile = controller.state.read("profile");
            String base = profile == null ? "" : profile.optString("serverURL");
            String token = profile == null ? "" : profile.optString("companionToken");
            if (base.isEmpty() || token.isEmpty()) throw new UserError(R.string.error_enroll_this_device_first);
            java.util.List<String> settingHosts = new java.util.ArrayList<>();
            JSONArray raw = ServerClient.reference(base, token).optJSONArray("settingHosts");
            for (int i = 0; raw != null && i < raw.length(); i++) settingHosts.add(raw.optString(i));
            java.util.List<String> all = BlockList.parse(ServerClient.blocklist(base));
            JSONObject settings = controller.localStatus().optJSONObject("settings");
            boolean applied = settings != null && settings.optBoolean("applied");
            blockHosts = BlockList.visible(all, settingHosts, applied);
            blockHidesSettingHosts = blockHosts.size() < all.size();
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
