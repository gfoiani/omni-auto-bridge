package dev.omniautobridge;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Triggered when the user dismisses the car copy. For a chat, relays the app's own delete
 * intent and removes its notification. Alerts stay on the phone. Then drops the bridge copy.
 */
public class DismissReceiver extends BroadcastReceiver {
    private static final String TAG = "DismissReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        String key = intent.getStringExtra(BridgeNotifier.EXTRA_KEY);
        if (key == null) {
            return;
        }
        BridgeStore.Target target = BridgeStore.get(key);
        String identity = intent.getStringExtra(BridgeNotifier.EXTRA_IDENTITY);
        if (target != null && identity != null && !target.isMeantBy(identity)) {
            return; // the notification now holds something else
        }
        if (target != null && CarState.isConnected(context)) {
            if (target.deleteIntent != null) {
                try {
                    target.deleteIntent.send();
                } catch (PendingIntent.CanceledException | RuntimeException e) {
                    // The app already dismissed it: only the copy is left to remove.
                    Log.w(TAG, "Could not dismiss the original notification", e);
                }
            }
            if (target.notificationKey != null) {
                BridgeListener.cancelSourceNotification(target.notificationKey);
            }
        }
        BridgeNotifier.cancel(context, key);
    }
}
