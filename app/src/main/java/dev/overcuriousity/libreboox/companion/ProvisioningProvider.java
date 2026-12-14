package dev.overcuriousity.libreboox.companion;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

/**
 * {@code content call --uri content://dev.overcuriousity.libreboox.companion.provision --method <m>}:
 * the USB installer's entry point. Exported, but every call is refused unless it comes from the adb
 * shell (uid 2000; S0 showed an ordinary app is refused). All work is in {@link Provisioning}.
 */
public final class ProvisioningProvider extends ContentProvider {
    private Provisioning provisioning;

    @Override public boolean onCreate() {
        Context context = getContext();
        if (context == null) return false;
        // Every process start passes here: finish the installer's "USB debugging off" if it is due.
        UsbDebuggingSwitch.apply(context, false, () -> { });
        return true;
    }

    private synchronized Provisioning provisioning() {
        if (provisioning == null) provisioning = new Provisioning(Binder::getCallingUid, device(getContext().getApplicationContext()));
        return provisioning;
    }

    private static Provisioning.Device device(Context context) {
        Coordinator coordinator = Coordinator.get(context);
        PrivateState state = new PrivateState(context);
        return new Provisioning.Device() {
            public String installationId() throws Exception { return state.installationId(); }
            public String connectionPhase() throws Exception {
                JSONObject journal = state.read("transition");
                return journal == null ? null : journal.optString("phase");
            }
            public Provisioning.Connection connection(String base) throws Exception {
                ConnectionState live = new ConnectionState(coordinator.controller.status());
                JSONObject profile = state.read("profile");
                if (live.screen != ConnectionState.Screen.CONNECTED || profile == null) return Provisioning.Connection.NOT_CONFIRMED;
                if (!base.equals(profile.optString("serverURL"))) return Provisioning.Connection.OTHER_SERVER;
                // The server running setup is the one asked: a 401 means it removed this tablet.
                // Any other failure cannot tell, and the tablet's own settings are connected.
                try { ServerClient.endpoints(base, profile.optString("companionToken")); }
                catch (Exception e) { if (ServerClient.forgotten(e)) return Provisioning.Connection.FORGOTTEN; }
                return Provisioning.Connection.CONNECTED;
            }
            public String conflictingPackage() { return ConflictCheck.blocking(ConflictCheck.installed(context.getPackageManager())); }
            public boolean start(String base, String code, Provisioning.Done done) { return coordinator.provision(base, code, done); }
            public void armUsbDebuggingOff() throws Exception { UsbDebugging.arm(UsbDebuggingSwitch.device(context, state)); }
            public void disarmUsbDebuggingOff() throws Exception { UsbDebugging.disarm(UsbDebuggingSwitch.device(context, state)); }
            public String reason(Exception e) {
                for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                    if (cause instanceof UserError) {
                        try { return context.getResources().getResourceEntryName(((UserError)cause).message); }
                        catch (android.content.res.Resources.NotFoundException ignored) { return "unexpected"; }
                    }
                }
                return "unexpected";
            }
        };
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        // The uid check comes first inside Provisioning.call; nothing is read from extras before it.
        Map<String, String> in = new HashMap<>();
        if (Binder.getCallingUid() == Provisioning.SHELL_UID && extras != null) {
            for (String key : new String[]{"url", "code"}) {
                String value = extras.getString(key);
                if (value != null) in.put(key, value);
            }
        }
        Map<String, String> result = provisioning().call(method, in);
        Bundle out = new Bundle();
        for (Map.Entry<String, String> e : result.entrySet()) out.putString(e.getKey(), e.getValue());
        return out;
    }

    // Not a data provider: only call() is offered.
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { throw new SecurityException("call only"); }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new SecurityException("call only"); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new SecurityException("call only"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new SecurityException("call only"); }
}
