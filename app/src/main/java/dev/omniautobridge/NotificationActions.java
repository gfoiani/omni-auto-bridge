package dev.omniautobridge;

import android.app.Notification;
import android.app.RemoteInput;

/** Finds the actions a messaging notification offers. */
final class NotificationActions {
    private NotificationActions() {
    }

    static Notification.Action findReply(Notification notification) {
        if (notification.actions == null) {
            return null;
        }
        for (Notification.Action action : notification.actions) {
            RemoteInput[] inputs = action.getRemoteInputs();
            if (inputs != null && inputs.length > 0 && action.actionIntent != null) {
                return action;
            }
        }
        return null;
    }

    static Notification.Action findMarkRead(Notification notification) {
        if (notification.actions == null) {
            return null;
        }
        for (Notification.Action action : notification.actions) {
            if (action.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) {
                return action;
            }
        }
        return null;
    }
}
