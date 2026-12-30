package dev.omniautobridge;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.List;

/** Turns one notification into its car copy and remembers where the driver's answer must go. */
final class MirrorEngine {
    private static final String TAG = "MirrorEngine";

    private MirrorEngine() {
    }

    static void mirror(Context context, StatusBarNotification sbn) {
        mirror(context, sbn, NotificationKind.MESSAGE);
    }

    static void mirror(Context context, StatusBarNotification sbn, NotificationKind kind) {
        String key = sbn.getKey();
        Mirror mirror = rememberTarget(context, sbn, kind);

        // Apps repost unread chats whenever one of them changes. The target above is refreshed
        // each time, but only new content is announced.
        if (BridgeStore.isAlreadyAnnounced(key, mirror.fingerprint())
                || mirror.endsWithOwnMessage()
                || isSilentUpdate(sbn, kind)) {
            return;
        }
        if (BridgeNotifier.postMirror(context, key, mirror,
                largeIcon(context, sbn.getNotification()))) {
            BridgeStore.markAnnounced(key, mirror.fingerprint());
            if (kind == NotificationKind.ALERT) {
                BridgeStore.ask(key, mirror.identity());
            }
        }
    }

    /** Remembers where answers to this notification go, without showing anything. */
    static void rememberTarget(Context context, StatusBarNotification sbn) {
        rememberTarget(context, sbn, NotificationKind.of(sbn.getNotification()));
    }

    private static Mirror rememberTarget(Context context, StatusBarNotification sbn,
                                         NotificationKind kind) {
        if (kind == NotificationKind.ALERT) {
            List<VoiceCommand> commands = VoiceCommand.readAll(sbn.getNotification());
            Mirror mirror = MirrorReader.readAlert(context, sbn, commands);
            // Dismissing an alert in the car must not delete it from the phone, so there is no
            // delete intent and no key to cancel.
            BridgeStore.put(sbn.getKey(), new BridgeStore.Target(
                    null, null, null, null, null, mirror.title(), false, commands,
                    mirror.identity()));
            return mirror;
        }
        Mirror mirror = MirrorReader.readMessage(context, sbn);
        rememberChat(sbn, mirror);
        return mirror;
    }

    private static void rememberChat(StatusBarNotification sbn, Mirror mirror) {
        Notification notification = sbn.getNotification();
        // The title must never identify a chat: two contacts can share a name, and a reply would
        // then reach the wrong person.
        String key = sbn.getKey();
        Notification.Action reply = NotificationActions.findReply(notification);
        Notification.Action markRead = NotificationActions.findMarkRead(notification);
        if (reply == null && markRead == null) {
            BridgeStore.remove(key);
            return;
        }
        BridgeStore.put(key, new BridgeStore.Target(
                reply != null ? reply.actionIntent : null,
                reply != null ? reply.getRemoteInputs() : null,
                markRead != null ? markRead.actionIntent : null,
                notification.deleteIntent,
                key, mirror.title(), false, List.of(), mirror.identity()));
    }

    /** The app asked the phone not to sound again for this update, so the car stays quiet too. */
    private static boolean isSilentUpdate(StatusBarNotification sbn, NotificationKind kind) {
        return kind == NotificationKind.ALERT
                && (sbn.getNotification().flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0
                && BridgeStore.wasAnnounced(sbn.getKey());
    }

    private static Bitmap largeIcon(Context context, Notification notification) {
        Icon icon = notification.getLargeIcon();
        if (icon == null) {
            return null;
        }
        try {
            return Bitmaps.from(icon.loadDrawable(context));
        } catch (RuntimeException e) {
            Log.w(TAG, "Unreadable picture: the app icon is used instead", e);
            return null;
        }
    }
}
