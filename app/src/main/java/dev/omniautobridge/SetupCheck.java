package dev.omniautobridge;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.PowerManager;

import androidx.core.app.NotificationManagerCompat;

import java.util.List;
import java.util.Set;

/** One thing the bridge needs before messages can reach the car, and whether it is in place. */
record SetupCheck(Item item, State state) {
    static final String ANDROID_AUTO = "com.google.android.projection.gearhead";

    enum Item { NOTIFICATIONS, LISTENER, ANDROID_AUTO_LISTENER, BATTERY, UNKNOWN_SOURCES }

    /** UNVERIFIED: Android offers no way to read the setting, so only the user can tell. */
    enum State { DONE, MISSING, UNVERIFIED }

    static List<SetupCheck> readAll(Context context) {
        Set<String> listeners = NotificationManagerCompat.getEnabledListenerPackages(context);
        PowerManager power = context.getSystemService(PowerManager.class);
        return List.of(
                granted(Item.NOTIFICATIONS, canAlert(context)),
                granted(Item.LISTENER, listeners.contains(context.getPackageName())),
                granted(Item.ANDROID_AUTO_LISTENER, listeners.contains(ANDROID_AUTO)),
                granted(Item.BATTERY,
                        power.isIgnoringBatteryOptimizations(context.getPackageName())),
                new SetupCheck(Item.UNKNOWN_SOURCES, Prefs.unknownSourcesConfirmed(context)
                        ? State.DONE : State.UNVERIFIED));
    }

    static int count(List<SetupCheck> checks, State state) {
        return (int) checks.stream().filter(check -> check.state() == state).count();
    }

    private static SetupCheck granted(Item item, boolean granted) {
        return new SetupCheck(item, granted ? State.DONE : State.MISSING);
    }

    /** Without sound the car shows nothing, without pop-ups it shows no banner to answer from. */
    private static boolean canAlert(Context context) {
        NotificationChannel channel = context.getSystemService(NotificationManager.class)
                .getNotificationChannel(BridgeNotifier.CHANNEL_MESSAGES);
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
                && channel != null
                && channel.getImportance() >= NotificationManager.IMPORTANCE_HIGH;
    }
}
