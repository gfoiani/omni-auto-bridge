package dev.omniautobridge;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Android Auto triggers the notification's mark-as-read action when the user taps the
 * message on the car screen. Relay it to the app's own mark-as-read action when one is
 * available, then remove the bridge copy.
 */
public class MarkReadReceiver extends BroadcastReceiver {
    private static final String TAG = "MarkReadReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        String key = intent.getStringExtra(BridgeNotifier.EXTRA_KEY);
        if (key == null) {
            return;
        }
        String identity = intent.getStringExtra(BridgeNotifier.EXTRA_IDENTITY);
        Context app = context.getApplicationContext();
        TargetResolver.resolve(app, key, this::goAsync, target -> {
            if (target != null && identity != null && !target.isMeantBy(identity)) {
                return; // the notification now holds another chat, still unread
            }
            if (target != null && target.readIntent != null) {
                try {
                    target.readIntent.send();
                } catch (PendingIntent.CanceledException | RuntimeException e) {
                    // The original notification is gone; just drop the bridge copy.
                    Log.w(TAG, "Could not mark the chat as read", e);
                }
            }
            BridgeNotifier.cancel(app, key);
        });
    }
}
