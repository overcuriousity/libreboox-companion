package dev.overcuriousity.libreboox.companion;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import org.json.JSONObject;

/** Android side of {@link UsbDebugging}: Settings.Global, the private flag, the owner's notice. */
public final class UsbDebuggingSwitch extends BroadcastReceiver {
    private static final String FLAG = "usb-debugging-off", CHANNEL = "setup";
    private static final int NOTICE = 1;

    static UsbDebugging.Device device(Context context, PrivateState state) {
        ContentResolver resolver = context.getContentResolver();
        return new UsbDebugging.Device() {
            public int bootCount() { return Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1); }
            public int adbEnabled() { return Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0); }
            public void disableAdb() { Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 0); }
            public JSONObject flag() throws Exception { return state.read(FLAG); }
            public void writeFlag(JSONObject value) throws Exception { state.write(FLAG, value); }
            public void clearFlag() { state.delete(FLAG); }
        };
    }

    /** Off the main thread; called on BOOT_COMPLETED and whenever the app process starts. */
    static void apply(Context context, boolean bootCompleted, Runnable after) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                UsbDebugging.Outcome outcome = UsbDebugging.apply(device(app, new PrivateState(app)), bootCompleted);
                NotificationManager manager = app.getSystemService(NotificationManager.class);
                if (outcome == UsbDebugging.Outcome.STILL_ON) notice(app, manager);
                else if (outcome == UsbDebugging.Outcome.OFF && manager != null) manager.cancel(NOTICE);
            } catch (Exception e) {
                android.util.Log.w("libreboox", "USB debugging switch failed: " + e.getClass().getSimpleName());
            } finally { after.run(); }
        }, "usb-debugging-off").start();
    }

    // Best effort: without the notification permission the home screen still says it.
    private static void notice(Context context, NotificationManager manager) {
        if (manager == null || !manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, context.getString(R.string.notification_channel_setup), NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String text = context.getString(R.string.usb_debugging_still_on);
        manager.notify(NOTICE, new Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .build());
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        PendingResult pending = goAsync();
        apply(context, true, pending::finish);
    }
}
