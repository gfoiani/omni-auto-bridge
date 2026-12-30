package dev.omniautobridge;

import android.app.Notification;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;

import java.util.Set;

/** Tells conversations and alerts apart from what only makes sense on the phone. */
enum NotificationKind {
    MESSAGE,
    ALERT,
    IGNORED;

    private static final int NOT_AN_ALERT_FLAGS = Notification.FLAG_GROUP_SUMMARY
            | Notification.FLAG_ONGOING_EVENT
            | Notification.FLAG_FOREGROUND_SERVICE;
    private static final Set<String> MESSAGE_CATEGORIES =
            Set.of(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL);
    private static final Set<String> STATUS_CATEGORIES = Set.of(
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE);

    static NotificationKind of(Notification notification) {
        if (notification == null
                || (notification.flags & NOT_AN_ALERT_FLAGS) != 0
                || Notification.CATEGORY_CALL.equals(notification.category)
                // The phone hides these on the lock screen: passengers must not hear them.
                || notification.visibility == Notification.VISIBILITY_SECRET) {
            return IGNORED;
        }
        if (isMessage(notification)) {
            return MESSAGE;
        }
        return isStatus(notification) || isEmpty(notification.extras) ? IGNORED : ALERT;
    }

    private static boolean isMessage(Notification notification) {
        return contains(MESSAGE_CATEGORIES, notification.category)
                || NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(notification) != null
                || NotificationActions.findReply(notification) != null;
    }

    private static boolean isStatus(Notification notification) {
        Bundle extras = notification.extras;
        return contains(STATUS_CATEGORIES, notification.category)
                || extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                || extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
    }

    private static boolean isEmpty(Bundle extras) {
        return TextUtils.isEmpty(extras.getCharSequence(Notification.EXTRA_TITLE))
                && TextUtils.isEmpty(extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    /** Immutable sets reject null, which is what an uncategorized notification has. */
    private static boolean contains(Set<String> categories, String category) {
        return category != null && categories.contains(category);
    }
}
