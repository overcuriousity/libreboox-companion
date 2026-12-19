package dev.overcuriousity.libreboox.companion;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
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
import android.os.SystemClock;
import android.util.Log;
import org.json.JSONObject;

/**
 * Android side of {@link FilterState}: the switch, boot start (BOOT_COMPLETED) and resume after
 * another VPN. The filter and another VPN take turns ({@link ResumePolicy}): the companion never
 * calls VpnService.prepare() while a VPN is, or may be, there, because with the owner's earlier
 * consent prepare() alone takes the slot back.
 *
 * <p>After a revoke: a pause record ({@code filter-pause}), a VPN watch (network callback with a
 * PendingIntent, fires when a VPN network appears, also in a new process) and a normal job that
 * waits at least {@link ResumePolicy#GRACE_MS} and for a non-VPN default network. The job resumes
 * only if a foreign VPN was seen and is gone; if none ever appeared, the switch goes off.
 * Never starts an activity, never sets always-on or lockdown; every failure leaves the filter off.
 */
public final class FilterControl extends BroadcastReceiver {
    private static final String TAG = "librebooxFilter";
    static final String STATE_KEY = "filter", PAUSE_KEY = "filter-pause";
    static final String ACTION_VPN_SEEN = "dev.overcuriousity.libreboox.companion.filter.VPN_SEEN";
    private static final int RESUME_JOB = 0x6c62_0001, VPN_WATCH = 1;
    /** Re-check interval while a VPN is (or may be) still there: bounded, never a tight loop. */
    private static final long RECHECK_MS = 5 * 60_000L;
    /** The bind fallback is released after this; by then Android holds its own VPN binding. */
    private static final long BIND_HOLD_MS = 15_000L;
    /** Boot start waits so a VPN that comes up at boot (always-on, auto-connect) gets the slot first. */
    private static final long BOOT_DELAY_MS = 8_000L; // short: Android's boot allowance for background starts is brief

    @SuppressLint("StaticFieldLeak") // the application context only
    private static Context app;
    private static FilterState state;

    private static final DnsFilterService.Listener LISTENER = new DnsFilterService.Listener() {
        @Override public void onRevoked() { // main thread
            FilterState s = stateOrNull();
            if (s == null) return;
            s.onRevoked();
            if (!s.switchOn()) return;
            Context c = app;
            new Thread(() -> beginPause(c, false), "filter-pause").start();
        }

        @Override public void onStarted() {
            FilterState s = stateOrNull();
            // Switched off while this start was in flight: take the tunnel down again.
            if (s != null && !s.switchOn()) { DnsFilterService.stopNow(); return; }
            if (s != null) s.onStarted();
            endPause(app, true);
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

    /**
     * The app was opened: shows the real state of a fresh process. With a pause record the open goes
     * through the resume job's turn-taking check ({@link ResumePolicy#decide}), so it never calls
     * prepare() or starts while the grace window runs or a VPN is, or may be, there. Off the main thread.
     */
    static void onAppOpen(Context context) {
        state(context);
        apply(context, new PrivateState(app).exists(PAUSE_KEY));
    }

    /** The owner's switch. Off: stops the filter and forgets any pause and resume watch. Off the main thread. */
    static void setSwitch(Context context, boolean on) throws Exception {
        FilterState s = state(context);
        s.setSwitch(on);
        if (on) {
            apply(context, false);
        } else {
            endPause(app, true);
            DnsFilterService.stopNow();
        }
    }

    /**
     * Brings the filter to what the switch says, in {@link ResumePolicy#next} order: on boot,
     * when the app opens, after switching on, and from the resume job. Off the main thread.
     */
    static void apply(Context context, boolean fromResumeJob) {
        FilterState s = state(context);
        ResumePolicy.Vpn vpn = vpnNetworks(app);
        boolean running = DnsFilterService.running();
        ResumePolicy.Step step = ResumePolicy.next(s.switchOn(), s.listStored(), running, vpn);
        switch (step) {
            case OFF:
            case NO_LIST: // the list fetch (C6) starts it later
                // A tunnel that came up behind an OFF switch (a raced start) goes down here.
                if (ResumePolicy.stopTunnel(step, running)) DnsFilterService.stopNow();
                endPause(app, !fromResumeJob);
                return;
            case RUNNING:
                s.onStarted();
                endPause(app, !fromResumeJob);
                return;
            default:
                break;
        }
        if (fromResumeJob) {
            if (!resumeAllowed(s, vpn)) return;
        } else if (vpn != ResumePolicy.Vpn.NONE) {
            // Opened or booted while a VPN is (or may be) there: resume once it is gone.
            s.onRevoked();
            beginPause(app, true);
            return;
        }
        if (!s.onOtherVpnGone()) return;
        endPause(app, !fromResumeJob);
        if (VpnService.prepare(app) != null) { s.onPermissionMissing(); return; } // the app asks the owner
        if (!start(app)) s.onStopped();
    }

    /** The resume job's turn-taking check; false when it waits again or gave up. */
    private static boolean resumeAllowed(FilterState s, ResumePolicy.Vpn vpn) {
        PrivateState ps = new PrivateState(app);
        JSONObject pause = readPause(ps);
        // No record (unreadable): nothing proves a foreign VPN, so the safe side: give up rather than take the slot.
        boolean saw = (pause != null && pause.optBoolean("saw", false)) || vpn == ResumePolicy.Vpn.PRESENT;
        long at = pause == null ? -1 : pause.optLong("at", -1);
        long now = SystemClock.elapsedRealtime();
        long since = at < 0 || at > now ? -1 : now - at;
        switch (ResumePolicy.decide(saw, vpn, since)) {
            case WAIT:
                if (saw && pause != null && !pause.optBoolean("saw", false)) writePause(ps, at, true);
                s.onRevoked();
                scheduleResume(app, since >= 0 && since < ResumePolicy.GRACE_MS ? ResumePolicy.GRACE_MS - since : RECHECK_MS);
                return false;
            case GIVE_UP:
                // Revoked and no other VPN ever came: the owner disconnected us in Android's VPN dialog.
                endPause(app, false);
                s.onPauseEnded();
                try {
                    s.setSwitch(false);
                } catch (Exception e) {
                    Log.w(TAG, "switch-off not saved: " + e.getClass().getSimpleName());
                }
                return false;
            default:
                return true;
        }
    }

    /** VPN networks while our filter is down; UNKNOWN when Android does not say (never treated as "none"). */
    @SuppressWarnings("deprecation") // getAllNetworks: the only call that also lists VPNs this app is not routed through
    static ResumePolicy.Vpn vpnNetworks(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            if (cm == null) return ResumePolicy.Vpn.UNKNOWN;
            Network[] all = cm.getAllNetworks();
            if (all == null) return ResumePolicy.Vpn.UNKNOWN;
            boolean unknown = false;
            for (Network n : all) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps == null) unknown = true;
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && !own(caps)) return ResumePolicy.Vpn.PRESENT;
            }
            return unknown ? ResumePolicy.Vpn.UNKNOWN : ResumePolicy.Vpn.NONE;
        } catch (RuntimeException e) {
            return ResumePolicy.Vpn.UNKNOWN;
        }
    }

    /** Our own (closing) tunnel: Android shows the owner uid only to the VPN's own app. */
    private static boolean own(NetworkCapabilities caps) {
        return caps.getOwnerUid() == android.os.Process.myUid();
    }

    // ---- pause: record, VPN watch, resume job ----

    /** Starts (or renews) a pause; {@code saw}: a foreign VPN is already known. */
    static void beginPause(Context context, boolean saw) {
        PrivateState ps = new PrivateState(context);
        JSONObject old = readPause(ps);
        boolean known = saw || (old != null && old.optBoolean("saw", false));
        writePause(ps, SystemClock.elapsedRealtime(), known);
        watchVpn(context, true);
        scheduleResume(context, ResumePolicy.GRACE_MS);
    }

    /** Ends a pause: record, watch and (unless the job itself is running) the job. */
    static void endPause(Context context, boolean cancelJob) {
        if (context == null) return;
        watchVpn(context, false);
        if (cancelJob) {
            JobScheduler js = context.getSystemService(JobScheduler.class);
            if (js != null) js.cancel(RESUME_JOB);
        }
        new PrivateState(context).delete(PAUSE_KEY);
    }

    private static JSONObject readPause(PrivateState ps) {
        try {
            return ps.read(PAUSE_KEY);
        } catch (Exception e) {
            return null;
        }
    }

    private static void writePause(PrivateState ps, long at, boolean saw) {
        try {
            ps.write(PAUSE_KEY, new JSONObject().put("at", at).put("saw", saw));
        } catch (Exception e) {
            Log.w(TAG, "pause not saved: " + e.getClass().getSimpleName());
        }
    }

    /** Network callback with a PendingIntent: Android sends it when a VPN network appears, also to a dead process. */
    private static void watchVpn(Context context, boolean on) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            if (cm == null) return;
            Intent seen = new Intent(context, FilterControl.class).setAction(ACTION_VPN_SEEN);
            // Mutable: Android adds the network to the intent (required from API 31); explicit, so safe.
            int mutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent pi = PendingIntent.getBroadcast(context, VPN_WATCH, seen, PendingIntent.FLAG_UPDATE_CURRENT | mutable);
            if (on) {
                cm.registerNetworkCallback(new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                        .build(), pi);
            } else {
                cm.unregisterNetworkCallback(pi);
            }
        } catch (RuntimeException e) {
            if (on) Log.w(TAG, "VPN watch failed: " + e.getClass().getSimpleName()); // unregistering one that is not there throws
        }
    }

    /** A normal job: waits at least {@code latencyMs} and for a default network that is not a VPN. */
    static void scheduleResume(Context context, long latencyMs) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        NetworkRequest noVpn = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        JobInfo job = new JobInfo.Builder(RESUME_JOB, new ComponentName(context, FilterResumeJob.class))
                .setRequiredNetwork(noVpn)
                .setMinimumLatency(Math.max(1_000L, latencyMs))
                .build();
        try {
            if (js.schedule(job) != JobScheduler.RESULT_SUCCESS) Log.w(TAG, "resume job not scheduled");
        } catch (RuntimeException e) {
            Log.w(TAG, "resume job not scheduled: " + e.getClass().getSimpleName());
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

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!boot && !ACTION_VPN_SEEN.equals(action)) return;
        PendingResult pending = goAsync();
        Context appContext = context.getApplicationContext();
        new Thread(() -> {
            try {
                if (boot) {
                    endPause(appContext, true); // a pause from an earlier boot is meaningless now
                    Thread.sleep(BOOT_DELAY_MS);
                    apply(appContext, false);
                } else {
                    vpnSeen(appContext, intent);
                }
            } catch (Exception e) {
                Log.w(TAG, "filter " + (boot ? "boot start" : "VPN watch") + " failed: " + e.getClass().getSimpleName());
            } finally {
                pending.finish();
            }
        }, boot ? "filter-boot" : "filter-vpn-seen").start();
    }

    /** A VPN network appeared while paused; our own filter is down then, so it is another app's. */
    @SuppressWarnings("deprecation") // getParcelableExtra(String, Class) needs API 33
    private static void vpnSeen(Context context, Intent intent) {
        if (DnsFilterService.running()) return;
        Network n = intent.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK);
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = n == null || cm == null ? null : cm.getNetworkCapabilities(n);
        // Counted only when Android shows a VPN that is not ours (our tunnel may still be closing);
        // a VPN already gone again is not counted: the safe side is giving up, never taking the slot.
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || own(caps)) return;
        PrivateState ps = new PrivateState(context);
        JSONObject pause = readPause(ps);
        if (pause == null || pause.optBoolean("saw", false)) return; // not paused (late delivery) or known
        writePause(ps, pause.optLong("at", -1), true);
    }
}
