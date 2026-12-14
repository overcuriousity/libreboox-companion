package dev.overcuriousity.libreboox.companion;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

/**
 * The USB installer's entry point, free of Android so it can be tested: every method first checks
 * that the caller is the adb shell (uid 2000) and refuses anyone else before touching anything.
 * Results are flat string maps; values never contain ',', '{', '}' or '=' so the runner can parse
 * {@code content call}'s "Result: Bundle[{k=v, ...}]" line.
 */
final class Provisioning {
    static final int SHELL_UID = 2000;
    interface Done { void finish(Exception failure); }
    interface Device {
        String installationId() throws Exception;
        /** The transition journal's phase, or null when this tablet never connected. */
        String connectionPhase() throws Exception;
        /** Enroll and connect on the app's single operation; false when another operation runs. */
        boolean start(String base, String code, Done done);
        void armUsbDebuggingOff() throws Exception;
        void disarmUsbDebuggingOff() throws Exception;
        /** A stable, language-free key for a failure (a UserError's string resource name). */
        String reason(Exception e);
    }
    private final IntSupplier callerUid;
    private final Device device;
    private final AtomicReference<String> state = new AtomicReference<>("idle");

    Provisioning(IntSupplier callerUid, Device device) { this.callerUid = callerUid; this.device = device; }

    Map<String, String> call(String method, Map<String, String> extras) {
        if (callerUid.getAsInt() != SHELL_UID) throw new SecurityException("only the adb shell may call this provider");
        try {
            // Any setup call but finish means a session is running: adb must not be switched off under it.
            if (!"finish".equals(method)) device.disarmUsbDebuggingOff();
            return switch (method == null ? "" : method) {
                case "whoami" -> ok("true").with("installationId", device.installationId());
                case "provision" -> provision(extras.get("url"), extras.get("code"));
                case "status" -> ok("true").with("state", status());
                case "finish" -> { device.armUsbDebuggingOff(); yield ok("true"); }
                default -> refuse("unknown-method");
            };
        } catch (Exception e) {
            return refuse("error:" + device.reason(e));
        }
    }

    private Result provision(String url, String code) throws Exception {
        String base;
        try { base = SafeURL.base(url == null ? "" : url); } catch (java.io.IOException e) { return refuse("bad-url"); }
        try { EndpointProfile.requireOwnServer(base); } catch (java.io.IOException e) { return refuse("boox-host"); }
        String secret = code == null ? "" : code.trim();
        if (secret.isEmpty()) return refuse("missing-code");
        String phase = device.connectionPhase();
        if (phase != null && !"restored".equals(phase)) return refuse("connected-already").with("phase", phase);
        String previous = state.get();
        // Only the caller that moves the state to running may start; a loser changes nothing.
        if ("running".equals(previous) || !state.compareAndSet(previous, "running")) return refuse("busy");
        if (!device.start(base, secret, failure -> state.set(failure == null ? "connected" : "failed:" + device.reason(failure)))) {
            state.compareAndSet("running", previous);
            return refuse("busy");
        }
        return ok("started");
    }
    private String status() throws Exception {
        String current = state.get();
        if (!"idle".equals(current)) return current;
        return "active".equals(device.connectionPhase()) ? "connected" : "idle";
    }
    static final class Result extends LinkedHashMap<String, String> {
        Result with(String key, String value) { put(key, value); return this; }
    }
    private static Result ok(String value) { return new Result().with("ok", value); }
    private static Result refuse(String reason) { return new Result().with("ok", "false").with("reason", reason); }
}
