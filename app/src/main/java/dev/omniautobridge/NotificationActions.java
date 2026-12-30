package dev.omniautobridge;

import android.app.Notification;
import android.app.RemoteInput;
import android.os.Build;

/** Finds the actions a messaging notification offers. */
final class NotificationActions {
    private NotificationActions() {
    }

    /** Whether the notification asks for a text, even if this app may not send one. */
    static boolean asksForReply(Notification notification) {
        if (notification.actions == null) {
            return false;
        }
        for (Notification.Action action : notification.actions) {
            if (takesText(action)) {
                return true;
            }
        }
        return false;
    }

    static Notification.Action findReply(Notification notification) {
        if (notification.actions == null) {
            return null;
        }
        for (Notification.Action action : notification.actions) {
            if (takesText(action) && !needsUnlock(action)) {
                return action;
            }
        }
        return null;
    }

    /** Sending an action's intent skips the unlock Android would ask for, so never send these. */
    static boolean needsUnlock(Notification.Action action) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && action.isAuthenticationRequired();
    }

    private static boolean takesText(Notification.Action action) {
        RemoteInput[] inputs = action.getRemoteInputs();
        return inputs != null && inputs.length > 0 && action.actionIntent != null;
    }

    static Notification.Action findMarkRead(Notification notification) {
        if (notification.actions == null) {
            return null;
        }
        for (Notification.Action action : notification.actions) {
            if (action.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                    && !needsUnlock(action)) {
                return action;
            }
        }
        return null;
    }
}
