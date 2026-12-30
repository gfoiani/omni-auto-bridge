package dev.omniautobridge;

import android.app.Notification;
import android.content.Context;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads what a notification says, in the form the car can present. */
final class MirrorReader {
    private static final int MAX_MESSAGES = 6;

    private MirrorReader() {
    }

    static Mirror readMessage(Context context, StatusBarNotification sbn) {
        Notification notification = sbn.getNotification();
        String source = InstalledApp.label(context, sbn.getPackageName());
        NotificationCompat.MessagingStyle style =
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification);
        String appName = InstalledApp.labelOrPackage(context, sbn.getPackageName());

        List<Mirror.Message> messages = style == null
                ? List.of() : readStyle(context, sbn, style, appName);
        String title = style == null ? null : text(style.getConversationTitle());
        if (messages.isEmpty()) {
            String sender = text(notification.extras.getCharSequence(Notification.EXTRA_TITLE));
            messages = List.of(new Mirror.Message(
                    fullText(notification, context.getString(R.string.new_message)),
                    when(sbn), sender == null ? appName : sender));
        }
        if (title == null) {
            title = lastIncomingSender(messages, appName);
        }
        return new Mirror(title, style != null && style.isGroupConversation(), messages, source,
                chatIdentity(notification, title));
    }

    /** An alert becomes one message from its app, followed by the buttons that can be spoken. */
    static Mirror readAlert(Context context, StatusBarNotification sbn,
                            List<VoiceCommand> commands) {
        Notification notification = sbn.getNotification();
        String appName = InstalledApp.labelOrPackage(context, sbn.getPackageName());
        String title = text(notification.extras.getCharSequence(Notification.EXTRA_TITLE));
        String hint = commands.isEmpty() ? null
                : context.getString(R.string.buttons_hint, VoiceCommand.labels(commands));
        String content = Stream.of(title, fullText(notification, null), hint)
                .filter(part -> !TextUtils.isEmpty(part))
                .collect(Collectors.joining("\n"));
        return new Mirror(appName, false,
                List.of(new Mirror.Message(content, when(sbn), appName)), null, content);
    }

    /** Titles may end with a count, as in "Family (2 messages)", which changes within a chat. */
    private static String chatIdentity(Notification notification, String title) {
        String shortcut = notification.getShortcutId();
        return shortcut != null ? shortcut : title.replaceFirst("\\s*\\([^()]*\\d[^()]*\\)$", "");
    }

    private static List<Mirror.Message> readStyle(Context context, StatusBarNotification sbn,
                                                  NotificationCompat.MessagingStyle style,
                                                  String appName) {
        List<NotificationCompat.MessagingStyle.Message> all = style.getMessages();
        List<Mirror.Message> messages = new ArrayList<>();
        for (NotificationCompat.MessagingStyle.Message message
                : all.subList(Math.max(0, all.size() - MAX_MESSAGES), all.size())) {
            CharSequence text = message.getText();
            Person person = message.getPerson();
            String name = person == null ? null : text(person.getName());
            messages.add(new Mirror.Message(
                    text == null ? context.getString(R.string.new_message) : text.toString(),
                    message.getTimestamp() > 0 ? message.getTimestamp() : when(sbn),
                    name == null ? appName : name,
                    isUser(person, style.getUser())));
        }
        return messages;
    }

    /** MessagingStyle leaves out the sender of messages written by the user. */
    private static boolean isUser(Person person, Person user) {
        return person == null || (person.getKey() != null && user != null
                && person.getKey().equals(user.getKey()));
    }

    private static String lastIncomingSender(List<Mirror.Message> messages, String appName) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (!messages.get(i).fromUser()) {
                return messages.get(i).sender();
            }
        }
        return appName;
    }

    private static String fullText(Notification notification, String fallback) {
        String big = text(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String text = big != null ? big
                : text(notification.extras.getCharSequence(Notification.EXTRA_TEXT));
        return text == null ? fallback : text;
    }

    private static long when(StatusBarNotification sbn) {
        long when = sbn.getNotification().when;
        return when > 0 ? when : sbn.getPostTime();
    }

    private static String text(CharSequence value) {
        return TextUtils.isEmpty(value) ? null : value.toString();
    }
}
