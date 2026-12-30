package dev.omniautobridge;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;

import java.util.List;
import java.util.Set;

final class BridgeNotifier {
    private static final String TAG = "BridgeNotifier";
    static final String CHANNEL_MESSAGES = "bridge_messages";
    static final String CHANNEL_STATUS = "bridge_status";
    static final String KEY_REPLY = "bridge_reply";
    static final String EXTRA_KEY = "bridge_key";
    static final String EXTRA_IDENTITY = "bridge_identity";
    static final String EXTRA_TITLE = "bridge_title";
    private static final String EXTRA_FINGERPRINT = "bridge_fingerprint";
    private static final String EXTRA_CHAT_TITLE = "bridge_chat_title";
    static final String ACTION_REPLY = "dev.omniautobridge.REPLY";
    static final String ACTION_MARK_READ = "dev.omniautobridge.MARK_READ";
    static final String ACTION_DISMISS = "dev.omniautobridge.DISMISS";
    static final String ACTION_CLEANUP = "dev.omniautobridge.CLEANUP";

    private static final int MIRROR_ID = 1;
    private static final String TEST_KEY_PREFIX = "test:";
    private static final int STATUS_ID = 0x7fffffff;
    private static final int CLEANUP_REQUEST = 4242;
    private static final long CLEANUP_INTERVAL_MS = 10 * 60 * 1000L;

    private BridgeNotifier() {
    }

    static void ensureChannels(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }

        NotificationChannel messages = new NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.channel_messages),
                NotificationManager.IMPORTANCE_HIGH);
        messages.setDescription(context.getString(
                R.string.channel_messages_description));
        // Android Auto ignores notifications that are not real alerts, so this channel
        // must sound. It does mean a second chime while driving.
        messages.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null);
        messages.enableVibration(true);
        messages.setShowBadge(true);
        messages.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(messages);

        NotificationChannel status = new NotificationChannel(
                CHANNEL_STATUS,
                context.getString(R.string.channel_status),
                NotificationManager.IMPORTANCE_LOW);
        status.setDescription(context.getString(R.string.channel_status_description));
        manager.createNotificationChannel(status);
    }

    /**
     * What a car action refers to. The data makes PendingIntents distinct, so neither another
     * notification nor a later use of the same one can overwrite what this copy answers to.
     */
    private static Intent carIntent(Context context, Class<?> receiver, String action,
                                    String key, Mirror mirror) {
        return new Intent(context, receiver)
                .setAction(action)
                .setData(Uri.fromParts("bridge", key, mirror.identity()))
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_IDENTITY, mirror.identity())
                .putExtra(EXTRA_TITLE, mirror.title());
    }

    /** True for the test message, failure alerts and requests for a text, which have no original notification. */
    static boolean isOwnKey(String key) {
        return key.startsWith(TEST_KEY_PREFIX) || ReplyNotices.isAlert(key)
                || WriteTo.isPrompt(key);
    }

    /** Android drops notifications that are not allowed without reporting an error. */
    private static boolean canPost(Context context) {
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_MESSAGES);
        return manager.areNotificationsEnabled() && channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** Returns whether the copy is shown. */
    static boolean postMirror(Context context, String key, Mirror mirror, Bitmap largeIcon) {
        if (mirror.messages().isEmpty()) {
            return false;
        }
        ensureChannels(context);
        if (!canPost(context)) {
            Log.w(TAG, "Notifications are off: the message is not shown in the car");
            return false;
        }

        // Match the notification shape used by working AA notification forwarders: only a
        // MessagingStyle, small icon, large icon, and the two invisible actions. Do not set a
        // content title/text/category or a fixed "when"; AA's messaging bridge parses the style
        // and uses the system post time for the "during this drive" check.
        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                        .setSmallIcon(R.drawable.ic_stat_message)
                        .setStyle(messagingStyle(context, mirror));
        Bundle extras = new Bundle();
        extras.putString(EXTRA_FINGERPRINT, mirror.fingerprint());
        extras.putString(EXTRA_CHAT_TITLE, mirror.title());
        extras.putString(EXTRA_IDENTITY, mirror.identity());
        builder.addExtras(extras);
        Bitmap icon = largeIcon != null ? largeIcon : defaultLargeIcon(context);
        if (icon != null) {
            builder.setLargeIcon(icon);
        }

        // Always attach a reply action, even for the test notification or a notification that
        // its app did not make reply-able. Android Auto requires the action to display the
        // messaging notification at all; the forwarders use a dummy action for the same reason.
        Intent replyIntent = carIntent(
                context, ReplyReceiver.class, ACTION_REPLY, key, mirror);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context, 0, replyIntent, flags);

        RemoteInput input = new RemoteInput.Builder(KEY_REPLY)
                .setLabel(context.getString(R.string.reply_action))
                .build();
        NotificationCompat.Action action = new NotificationCompat.Action.Builder(
                R.drawable.ic_reply, context.getString(R.string.reply_action), pendingIntent)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .addRemoteInput(input)
                .setAllowGeneratedReplies(true)
                .build();
        // Android Auto inserts its own reply UI from the semantic action. Keeping the
        // action invisible matches the notification shape AA's messaging bridge expects.
        builder.addInvisibleAction(action);

        // Android Auto requires a mark-as-read action on every messaging notification.
        Intent readIntent = carIntent(
                context, MarkReadReceiver.class, ACTION_MARK_READ, key, mirror);
        int readFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            readFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent readPendingIntent = PendingIntent.getBroadcast(
                context, 0, readIntent, readFlags);
        NotificationCompat.Action markReadAction = new NotificationCompat.Action.Builder(
                R.drawable.ic_stat_message, context.getString(R.string.mark_read_action),
                readPendingIntent)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build();
        builder.addInvisibleAction(markReadAction);

        // Dismissing the car copy relays the app's own delete intent (and removes its
        // notification, for chats), so the phone and head unit clear together.
        Intent dismissIntent = carIntent(
                context, DismissReceiver.class, ACTION_DISMISS, key, mirror);
        int dismissFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            dismissFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        builder.setDeleteIntent(PendingIntent.getBroadcast(
                context, 0, dismissIntent, dismissFlags));

        try {
            NotificationManagerCompat.from(context).notify(key, MIRROR_ID, builder.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Notification permission missing", e);
            return false;
        }
        BridgeStore.addMirror(key);
        Prefs.setMirrorsActive(context, true);
        scheduleCleanup(context);
        return true;
    }

    private static NotificationCompat.MessagingStyle messagingStyle(Context context,
                                                                    Mirror mirror) {
        Person self = new Person.Builder()
                .setName(context.getString(R.string.me)).setKey("self").build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(self);
        style.setGroupConversation(mirror.group());
        if (mirror.group()) {
            style.setConversationTitle(mirror.withSource(mirror.title()));
        }
        for (Mirror.Message message : mirror.messages()) {
            style.addMessage(message.text(), message.when(),
                    message.fromUser() ? null : sender(mirror, message));
        }
        return style;
    }

    private static Person sender(Mirror mirror, Mirror.Message message) {
        // A group already names the app in its title.
        String name = mirror.group() ? message.sender() : mirror.withSource(message.sender());
        return new Person.Builder().setName(name).setKey("person:" + name).build();
    }

    private static Bitmap defaultLargeIcon(Context context) {
        try {
            return Bitmaps.from(context.getDrawable(R.mipmap.ic_launcher));
        } catch (RuntimeException e) {
            Log.w(TAG, "The app icon cannot be drawn", e);
            return null;
        }
    }

    static void postTest(Context context) {
        String appName = context.getString(R.string.app_name);
        String key = TEST_KEY_PREFIX + System.currentTimeMillis();
        BridgeStore.put(key, new BridgeStore.Target(
                null, null, null, null, null, appName, true));
        Mirror.Message message = new Mirror.Message(
                context.getString(R.string.test_message),
                System.currentTimeMillis(), appName);
        postMirror(context, key, new Mirror(appName, false, List.of(message)), null);
    }

    static void postStatus(Context context, int titleRes, CharSequence text) {
        ensureChannels(context);
        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL_STATUS)
                        .setSmallIcon(R.drawable.ic_stat_message)
                        .setContentTitle(context.getString(titleRes))
                        .setContentText(text)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                        .setAutoCancel(true)
                        .setTimeoutAfter(6000)
                        .setPriority(NotificationCompat.PRIORITY_LOW);
        try {
            NotificationManagerCompat.from(context).notify(STATUS_ID, builder.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Notification permission missing", e);
        }
    }

    static void cancel(Context context, String key) {
        if (key == null) {
            return;
        }
        NotificationManagerCompat.from(context).cancel(key, MIRROR_ID);
        // Keep the reply/mark-read target: the car copy can still be on screen, and the app's
        // PendingIntent remains usable even if the app has already replaced its notification.
        BridgeStore.removeMirror(key);
        if (BridgeStore.isEmpty()) {
            Prefs.setMirrorsActive(context, false);
            cancelCleanup(context);
        }
    }

    /** Removes copies whose original notification no longer exists, including leftovers. */
    static void cancelOrphans(Context context, Set<String> activeKeys) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            String key = copy.getTag();
            if (copy.getId() == MIRROR_ID && key != null
                    && !isOwnKey(key) && !activeKeys.contains(key)) {
                cancel(context, key);
                BridgeStore.forgetAnnounced(key);
                BridgeStore.forgetCommands(key);
            }
        }
    }

    /** After a process restart, learns from the copies still on screen what was announced. */
    static void restoreAnnounced(Context context, Set<String> activeKeys) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            String key = copy.getTag();
            String fingerprint = copy.getNotification().extras.getString(EXTRA_FINGERPRINT);
            if (copy.getId() == MIRROR_ID && key != null && fingerprint != null
                    && (activeKeys.contains(key) || isOwnKey(key))) {
                BridgeStore.addMirror(key);
                BridgeStore.markAnnounced(key, fingerprint);
                String identity = copy.getNotification().extras.getString(EXTRA_IDENTITY);
                if (identity != null && !isOwnKey(key)) {
                    BridgeStore.askAgain(key, identity);
                }
                Prefs.setMirrorsActive(context, true);
            }
        }
    }

    /** The chat's name as shown in its car copy, or null when there is no copy. */
    static String shownTitle(Context context, String key) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            if (copy.getId() == MIRROR_ID && key.equals(copy.getTag())) {
                return copy.getNotification().extras.getString(EXTRA_CHAT_TITLE);
            }
        }
        return null;
    }

    /** Removes every car copy. Notices about replies that were not sent stay on the phone. */
    static void cancelAll(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            if (copy.getId() == MIRROR_ID) {
                manager.cancel(copy.getTag(), MIRROR_ID);
            }
        }
        // A copy posted a moment ago may not be listed above yet.
        for (String key : BridgeStore.mirrorKeys()) {
            manager.cancel(key, MIRROR_ID);
        }
        BridgeStore.clear();
        Prefs.setMirrorsActive(context, false);
        cancelCleanup(context);
    }

    static void scheduleCleanup(Context context) {
        AlarmManager alarmManager =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        try {
            alarmManager.set(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + CLEANUP_INTERVAL_MS,
                    cleanupPendingIntent(context));
        } catch (Exception e) {
            Log.w(TAG, "Could not schedule cleanup", e);
        }
    }

    static void cancelCleanup(Context context) {
        AlarmManager alarmManager =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        alarmManager.cancel(cleanupPendingIntent(context));
    }

    private static PendingIntent cleanupPendingIntent(Context context) {
        Intent intent = new Intent(context, CleanupReceiver.class).setAction(ACTION_CLEANUP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, CLEANUP_REQUEST, intent, flags);
    }
}
