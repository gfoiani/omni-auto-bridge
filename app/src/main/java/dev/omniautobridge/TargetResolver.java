package dev.omniautobridge;

import android.content.BroadcastReceiver;
import android.content.Context;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Finds where a car action must be relayed. Targets hold PendingIntents, which cannot be saved,
 * so after a process restart they are read again from the phone's notifications.
 */
final class TargetResolver {
    private TargetResolver() {
    }

    /**
     * Runs the action with the chat's target, or with null when the chat has none any more.
     * The action runs at once if the target is known, otherwise on another thread.
     */
    static void resolve(Context context, String key,
                        Supplier<BroadcastReceiver.PendingResult> goAsync,
                        Consumer<BridgeStore.Target> action) {
        BridgeStore.Target known = WriteTo.isPrompt(key)
                ? WriteTo.target(context, key) : BridgeStore.get(key);
        if (known != null || BridgeNotifier.isOwnKey(key)
                || !BridgeListener.canReadNotifications(context)) {
            action.accept(known);
            return;
        }
        BroadcastReceiver.PendingResult pending = goAsync.get();
        new Thread(() -> {
            try {
                BridgeListener.restoreTarget(key);
                action.accept(BridgeStore.get(key));
            } finally {
                if (pending != null) {
                    pending.finish();
                }
            }
        }, "target-resolver").start();
    }
}
