package dev.omniautobridge;

import android.content.Context;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.util.List;

/**
 * Tells the driver that a reply was not sent: aloud in the car, and with a notice on the phone
 * that stays until it is dismissed, even after the car disconnects.
 */
final class ReplyNotices {
    private static final String TAG = "ReplyNotices";
    private static final String ALERT_KEY_PREFIX = "notice:";
    private static final int FAILURE_ID = 2;

    private ReplyNotices() {
    }

    static boolean isAlert(String key) {
        return key.startsWith(ALERT_KEY_PREFIX);
    }

    /** The chat a key stands for: answering a failure alert retries the reply to its chat. */
    static String chatKey(String key) {
        return isAlert(key) ? key.substring(ALERT_KEY_PREFIX.length()) : key;
    }

    static void postFailure(Context context, Answer answer, String chatTitle,
                            int titleRes, int detailRes) {
        String chat = chatTitle == null ? context.getString(R.string.unknown_chat) : chatTitle;
        post(context, answer, chatTitle, titleRes, context.getString(detailRes),
                context.getString(R.string.reply_failed_alert, chat));
    }

    /** Tells the driver that no button was pressed, and lets them answer again. */
    static void postUnknownCommand(Context context, Answer answer, String title,
                                   List<VoiceCommand> commands) {
        String detail = context.getString(R.string.command_unknown_detail,
                VoiceCommand.labels(commands));
        post(context, answer, title, R.string.command_unknown, detail, detail);
    }

    static void postButtonFailure(Context context, Answer answer, String title, String label) {
        String detail = context.getString(R.string.command_failed_detail, label);
        post(context, answer, title, R.string.command_failed, detail, detail);
    }

    static void postAlertChanged(Context context, Answer answer, String title) {
        String detail = context.getString(R.string.command_changed_detail);
        post(context, answer, title, R.string.command_unknown, detail, detail);
    }

    private static void post(Context context, Answer answer, String chatTitle,
                             int titleRes, String detail, String spoken) {
        BridgeNotifier.ensureChannels(context);
        NotificationCompat.Builder notice =
                new NotificationCompat.Builder(context, BridgeNotifier.CHANNEL_STATUS)
                        .setSmallIcon(R.drawable.ic_stat_message)
                        .setContentTitle(context.getString(titleRes))
                        .setContentText(detail)
                        .setSubText(chatTitle)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                        .setPriority(NotificationCompat.PRIORITY_LOW);
        try {
            NotificationManagerCompat.from(context).notify(answer.key(), FAILURE_ID, notice.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Notification permission missing", e);
        }
        if (CarState.isConnected(context)) {
            postCarAlert(context, answer, spoken);
        }
    }

    static void clear(Context context, String chatKey) {
        NotificationManagerCompat.from(context).cancel(chatKey, FAILURE_ID);
        BridgeNotifier.cancel(context, ALERT_KEY_PREFIX + chatKey);
    }

    /** Android Auto only presents messages, so the alert has to be one. */
    private static void postCarAlert(Context context, Answer answer, String text) {
        String appName = context.getString(R.string.app_name);
        Mirror alert = new Mirror(appName, false,
                List.of(new Mirror.Message(text, System.currentTimeMillis(), appName)),
                null, answer.identity());
        BridgeNotifier.postMirror(context, ALERT_KEY_PREFIX + answer.key(), alert, null);
    }
}
