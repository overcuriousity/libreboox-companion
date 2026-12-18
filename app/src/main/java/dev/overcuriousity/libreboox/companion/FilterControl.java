package dev.overcuriousity.libreboox.companion;

import android.annotation.SuppressLint;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import org.json.JSONObject;

/**
 * Android side of {@link FilterState}: the switch, boot start (BOOT_COMPLETED) and resume after
 * another VPN. Resume uses a {@link FilterResumeJob} whose network constraint is a non-VPN default
 * network, so it survives process death and runs only once the other VPN is gone. Never starts an
 * activity, never sets always-on or lockdown; every failure leaves the filter off (normal DNS).
 */
public final class FilterControl extends BroadcastReceiver {
    private static final String TAG = "librebooxFilter";
    static final String STATE_KEY = "filter";
    private static final int RESUME_JOB = 0x6c62_0001;
    /** Retry interval when the resume job runs but a VPN is still visible: bounded, never a tight loop. */
    private static final long RECHECK_MS = 5 * 60_000L;
    /** The bind fallback is released after this; by then Android holds its own VPN binding. */
    private static final long BIND_HOLD_MS = 15_000L;

    @SuppressLint("StaticFieldLeak") // the application context only
    private static Context app;
    private static FilterState state;

    private static final DnsFilterService.Listener LISTENER = new DnsFilterService.Listener() {
        @Override public void onRevoked() {
            FilterState s = stateOrNull();
            if (s == null) return;
            s.onRevoked();
            if (s.switchOn()) scheduleResume(app, false);
        }

        @Override public void onStarted() {
            FilterState s = stateOrNull();
            if (s != null) s.onStarted();
            cancelResume(app);
        }

        @Override public void onNotAllowed() {
            FilterState s = stateOrNull();
            if (s != null) s.onPermissionMissing();
        }

        @Override public void onStopped() {
            FilterState s = stateOrNull();
            if (s != null) s.onStopped();
        }
    };

    /** Wires the service's reports to the state; cheap, no I/O. */
    static synchronized void attach(Context context) {
        if (app == null) app = context.getApplicationContext();
        DnsFilterService.setListener(LISTENER);
    }

    /** The process's one state. First call reads the encrypted store: call off the main thread. */
    static synchronized FilterState state(Context context) {
        attach(context);
        if (state == null) state = new FilterState(store(new PrivateState(app)));
        return state;
    }

    private static FilterState stateOrNull() {
        synchronized (FilterControl.class) {
            return app == null ? null : state(app);
        }
    }

    static FilterState.Store store(PrivateState ps) {
        return new FilterState.Store() {
            @Override public JSONObject read() throws Exception { return ps.read(STATE_KEY); }
            @Override public void write(JSONObject value) throws Exception { ps.write(STATE_KEY, value); }
            @Override public boolean hasList() { return ps.exists(DnsFilterService.LIST_KEY); }
        };
    }

    /** The owner's switch. Off: stops the filter and forgets any resume watch. Off the main thread. */
    static void setSwitch(Context context, boolean on) throws Exception {
        FilterState s = state(context);
        s.setSwitch(on);
        if (on) {
            apply(context, false);
        } else {
            cancelResume(app);
            DnsFilterService.stopNow();
        }
    }

    /**
     * Brings the filter to what the switch says: on boot, when the app opens, after switching on,
     * and from the resume job. Off the main thread.
     */
    static void apply(Context context, boolean fromResumeJob) {
        FilterState s = state(context);
        if (!s.switchOn()) { cancelResume(app); return; }
        if (!s.shouldStart()) return; // NO_LIST: the list fetch (C6) starts it later
        if (DnsFilterService.running()) { s.onStarted(); cancelResume(app); return; }
        if (otherVpnActive(app)) {
            s.onRevoked();
            scheduleResume(app, fromResumeJob);
            return;
        }
        if (!s.onOtherVpnGone()) return;
        if (VpnService.prepare(app) != null) { s.onPermissionMissing(); return; } // the app asks the owner
        if (!start(app)) s.onStopped();
    }

    /** True when this app's default network is a VPN; called only while the filter itself is down. */
    static boolean otherVpnActive(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** startService, or binding when Android refuses a background start; false when both fail. */
    private static boolean start(Context context) {
        Intent intent = new Intent(context, DnsFilterService.class).setAction(DnsFilterService.ACTION_START);
        try {
            if (context.startService(intent) != null) return true;
        } catch (IllegalStateException | SecurityException refused) {
            Log.i(TAG, "background start refused; binding instead");
        }
        ServiceConnection hold = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) { }
            @Override public void onServiceDisconnected(ComponentName name) { }
        };
        try {
            if (!context.bindService(intent, hold, Context.BIND_AUTO_CREATE)) {
                context.unbindService(hold);
                return false;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "filter start failed: " + e.getClass().getSimpleName());
            return false;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try { context.unbindService(hold); } catch (RuntimeException ignored) { }
        }, BIND_HOLD_MS);
        return true;
    }

    /**
     * Waits for a default network that is not a VPN (the other VPN is gone). Expedited when
     * possible; {@code later} (a VPN was still seen when the job ran) waits {@link #RECHECK_MS} first.
     */
    static void scheduleResume(Context context, boolean later) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        NetworkRequest noVpn = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        ComponentName component = new ComponentName(context, FilterResumeJob.class);
        if (!later && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && schedule(js, new JobInfo.Builder(RESUME_JOB, component).setRequiredNetwork(noVpn).setExpedited(true))) return;
        JobInfo.Builder job = new JobInfo.Builder(RESUME_JOB, component).setRequiredNetwork(noVpn);
        if (later) job.setMinimumLatency(RECHECK_MS);
        if (!schedule(js, job)) Log.w(TAG, "resume job not scheduled");
    }

    private static boolean schedule(JobScheduler js, JobInfo.Builder job) {
        try {
            return js.schedule(job.build()) == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void cancelResume(Context context) {
        if (context == null) return;
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js != null) js.cancel(RESUME_JOB);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        PendingResult pending = goAsync();
        Context appContext = context.getApplicationContext();
        new Thread(() -> {
            try {
                apply(appContext, false);
            } catch (RuntimeException e) {
                Log.w(TAG, "boot start failed: " + e.getClass().getSimpleName());
            } finally {
                pending.finish();
            }
        }, "filter-boot").start();
    }
}
