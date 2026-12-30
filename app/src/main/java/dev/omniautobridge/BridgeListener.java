package dev.omniautobridge;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Watches the phone's notifications and passes on those of the apps the user chose. */
public class BridgeListener extends NotificationListenerService {
    private static final String TAG = "BridgeListener";

    // A restarted process gets its listener back within moments; a broadcast may run for 10 s.
    private static final long RESTORE_TIMEOUT_MS = 5_000;
    private static final long RESTORE_POLL_MS = 100;

    private static volatile BridgeListener instance;
    /** Handles notifications one at a time and in order. Tests wait on it. */
    final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        CarState.start(this);
        worker.execute(this::refreshActive);
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        worker.execute(this::refreshActive);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }
        worker.execute(() -> handleSafely(sbn));
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }
        String packageName = sbn.getPackageName();
        String key = sbn.getKey();
        worker.execute(() -> {
            if (AppRules.isOn(this, packageName)) {
                BridgeNotifier.cancel(this, key);
                BridgeStore.forgetAnnounced(key);
                BridgeStore.forgetCommands(key);
            }
        });
    }

    /** Removes the original notification from the phone when the car copy is dismissed. */
    static void cancelSourceNotification(String notificationKey) {
        BridgeListener listener = instance;
        if (listener == null || notificationKey == null) {
            return;
        }
        try {
            listener.cancelNotification(notificationKey);
        } catch (Exception e) {
            Log.w(TAG, "cancelNotification failed", e);
        }
    }

    static void refreshIfPossible(Context context) {
        BridgeListener listener = instance;
        if (listener != null) {
            listener.worker.execute(listener::refreshActive);
            return;
        }
        try {
            NotificationListenerService.requestRebind(
                    new ComponentName(context, BridgeListener.class));
        } catch (RuntimeException e) {
            Log.w(TAG, "requestRebind failed", e);
        }
    }

    /** Whether the listener is running, or will be once the system binds it again. */
    static boolean canReadNotifications(Context context) {
        return instance != null || NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.getPackageName());
    }

    /** Reads a chat's reply target again from its notification. Blocks: not for the UI. */
    static void restoreTarget(String key) {
        long deadline = SystemClock.elapsedRealtime() + RESTORE_TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            BridgeListener listener = instance;
            if (listener != null && listener.tryRestoreTarget(key)) {
                return;
            }
            try {
                Thread.sleep(RESTORE_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        Log.w(TAG, "The listener did not come back in time");
    }

    /** Returns false when the notifications cannot be read yet. */
    private boolean tryRestoreTarget(String key) {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) {
                return false;
            }
            Set<String> activeKeys = new HashSet<>();
            for (StatusBarNotification sbn : active) {
                if (!belongsInCar(sbn)) {
                    continue;
                }
                activeKeys.add(sbn.getKey());
                if (key.equals(sbn.getKey())) {
                    MirrorEngine.rememberTarget(this, sbn);
                }
            }
            // The action may remove the copy, the only record of what was announced.
            BridgeNotifier.restoreAnnounced(this, activeKeys);
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read active notifications", e);
            return false;
        }
    }

    private void refreshActive() {
        boolean connected = CarState.isConnected(this);
        if (!connected) {
            BridgeNotifier.cancelAll(this);
        }
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) {
                return;
            }
            if (!connected) {
                for (StatusBarNotification sbn : active) {
                    handleSafely(sbn); // only to learn which chats can be written to
                }
                return;
            }
            // Drop only copies whose notification disappeared while the service was dead, or whose
            // app was turned off. Clearing everything would announce every unread chat again.
            Set<String> activeKeys = new HashSet<>();
            for (StatusBarNotification sbn : active) {
                if (belongsInCar(sbn)) {
                    activeKeys.add(sbn.getKey());
                }
            }
            BridgeNotifier.cancelOrphans(this, activeKeys);
            BridgeNotifier.restoreAnnounced(this, activeKeys);
            for (StatusBarNotification sbn : active) {
                handleSafely(sbn);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read active notifications", e);
        }
    }

    /** One notification that cannot be mirrored must not stop the others or the app. */
    private void handleSafely(StatusBarNotification sbn) {
        try {
            handle(sbn);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not mirror a notification", e);
        }
    }

    private void handle(StatusBarNotification sbn) {
        NotificationKind kind = carKind(sbn);
        if (AppRules.isOn(this, sbn.getPackageName())) {
            rememberChat(sbn, kind);
        }
        if (kind == NotificationKind.IGNORED) {
            withdraw(sbn.getKey());
            return;
        }
        if (!CarState.isConnected(this)) {
            BridgeNotifier.cancel(this, sbn.getKey());
            return;
        }
        MirrorEngine.mirror(this, sbn, kind);
        if (!CarState.isConnected(this)) {
            // Disconnected meanwhile: the cleanup may have run before this copy existed.
            BridgeNotifier.cancelAll(this);
        }
    }

    /** The list of chats to write to is an extra: a problem there must not stop messages. */
    private void rememberChat(StatusBarNotification sbn, NotificationKind kind) {
        try {
            ChatBook.remember(this, sbn, kind);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not update the chats to write to", e);
        }
    }

    /** What the notification may be in the car, given what the user chose for its app. */
    private NotificationKind carKind(StatusBarNotification sbn) {
        AppMode mode = AppRules.mode(this, sbn.getPackageName());
        if (mode == AppMode.OFF) {
            return NotificationKind.IGNORED;
        }
        NotificationKind kind = NotificationKind.of(sbn.getNotification());
        boolean allowed = mode.allows(kind)
                && !(kind == NotificationKind.ALERT && isQuietOnThePhone(sbn));
        return allowed ? kind : NotificationKind.IGNORED;
    }

    private boolean belongsInCar(StatusBarNotification sbn) {
        try {
            return carKind(sbn) != NotificationKind.IGNORED;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unreadable notification: left on the phone", e);
            return false;
        }
    }

    /** An announced notification that no longer belongs in the car takes its copy with it. */
    private void withdraw(String key) {
        if (BridgeStore.wasAnnounced(key)) {
            BridgeNotifier.cancel(this, key);
            BridgeStore.forgetAnnounced(key);
            BridgeStore.forgetCommands(key);
        }
    }

    /** What does not make a sound on the phone must not interrupt the driver. */
    private boolean isQuietOnThePhone(StatusBarNotification sbn) {
        RankingMap rankings = getCurrentRanking();
        Ranking ranking = new Ranking();
        return rankings != null && rankings.getRanking(sbn.getKey(), ranking)
                && ranking.getImportance() < NotificationManager.IMPORTANCE_DEFAULT;
    }
}
