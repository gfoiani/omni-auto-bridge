package dev.omniautobridge;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The chats the driver can write to first. Only the app itself can send, through the reply action
 * of a notification it has shown, so a chat is known once it has written. Actions cannot be saved:
 * the list lives in memory and starts again with the process.
 */
final class ChatBook {
    private static final int MAX_CHATS = 20;

    /** @param name what the driver sees and hears, with the app it belongs to */
    record Chat(String id, String packageName, String title, String name, PendingIntent intent,
                RemoteInput[] inputs) {
    }

    // From the oldest to the most recent.
    private static final Map<String, Chat> chats = new LinkedHashMap<>();
    private static Runnable onChange = () -> { };

    private ChatBook() {
    }

    static synchronized void setListener(Runnable listener) {
        onChange = listener == null ? () -> { } : listener;
    }

    /** Looks at every notification of a chosen app, whether or not the car is connected. */
    static void remember(Context context, StatusBarNotification sbn, NotificationKind kind) {
        Notification notification = sbn.getNotification();
        Notification.Action reply = NotificationActions.findReply(notification);
        Mirror mirror = kind == NotificationKind.MESSAGE
                ? MirrorReader.readMessage(context, sbn) : null;
        String id = mirror == null ? null : id(sbn, mirror);
        Runnable changed;
        synchronized (ChatBook.class) {
            if (reply != null) {
                // Apps may recycle one action for several chats: the old one now writes to the
                // new chat, and must never be used again.
                chats.values().removeIf(chat ->
                        !chat.id().equals(id) && chat.intent().equals(reply.actionIntent));
            }
            if (id != null && reply == null) {
                chats.remove(id);
            } else if (id != null && isNamed(notification, mirror)) {
                chats.remove(id); // so that it goes back to the end
                chats.put(id, new Chat(id, sbn.getPackageName(), mirror.title(),
                        mirror.withSource(mirror.title()), reply.actionIntent,
                        reply.getRemoteInputs()));
                while (chats.size() > MAX_CHATS) {
                    chats.remove(chats.keySet().iterator().next());
                }
            }
            changed = onChange;
        }
        changed.run();
    }

    /** Most recent first. Chats that look the same are left out: the driver could pick wrong. */
    static synchronized List<Chat> all(Context context) {
        List<Chat> known = chats.values().stream()
                .filter(chat -> AppRules.isOn(context, chat.packageName()))
                .collect(Collectors.toList());
        List<Chat> distinct = new ArrayList<>(known.stream()
                .filter(chat -> known.stream().filter(other -> Speech.normalize(other.name())
                        .equals(Speech.normalize(chat.name()))).count() == 1)
                .collect(Collectors.toList()));
        Collections.reverse(distinct);
        return List.copyOf(distinct);
    }

    static Chat get(Context context, String id) {
        return all(context).stream().filter(chat -> chat.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * The chat a request asks for, or null when none or more than one fits. Requests come in any
     * language, so only names count: "write with Telegram to Anna" is Telegram and Anna.
     */
    static Chat find(Context context, CharSequence request) {
        String said = Speech.normalize(request);
        List<Chat> known = all(context);
        String app = appNamedIn(context, said);
        if (app == null) {
            List<Chat> atTheEnd = known.stream().filter(chat -> endsWith(said, chat.title()))
                    .collect(Collectors.toList());
            // Nothing else was said: the first words of a name are enough.
            return atTheEnd.isEmpty() ? only(known.stream()
                    .filter(chat -> isBeginning(said, chat.title())).collect(Collectors.toList()))
                    : longest(atTheEnd);
        }
        List<Chat> inApp = known.stream()
                .filter(chat -> app.equals(appName(context, chat.packageName())))
                .collect(Collectors.toList());
        String rest = (" " + said + " ").replaceFirst(" " + app + " ", " ").trim();
        List<Chat> named = inApp.stream().filter(chat -> contains(rest, chat.title()))
                .collect(Collectors.toList());
        if (!named.isEmpty()) {
            return longest(named);
        }
        String[] words = rest.split(" ");
        for (int first = 0; first < words.length; first++) {
            String end = String.join(" ", List.of(words).subList(first, words.length));
            List<Chat> similar = inApp.stream().filter(chat -> isBeginning(end, chat.title()))
                    .collect(Collectors.toList());
            if (!similar.isEmpty()) {
                return only(similar);
            }
        }
        return null;
    }

    /** Whether the request names a chosen app: then it is surely about writing. */
    static boolean namesAnApp(Context context, CharSequence request) {
        return appNamedIn(context, Speech.normalize(request)) != null;
    }

    private static String appNamedIn(Context context, String said) {
        return AppRules.chosen(context).stream().map(name -> appName(context, name))
                .filter(name -> contains(said, name))
                .max(Comparator.comparingInt(String::length)).orElse(null);
    }

    private static String appName(Context context, String packageName) {
        return Speech.normalize(InstalledApp.labelOrPackage(context, packageName));
    }

    private static boolean contains(String said, String name) {
        String words = Speech.normalize(name);
        return !words.isEmpty() && (" " + said + " ").contains(" " + words + " ");
    }

    private static boolean endsWith(String said, String name) {
        String words = Speech.normalize(name);
        return !words.isEmpty() && (" " + said).endsWith(" " + words);
    }

    private static boolean isBeginning(String said, String name) {
        return !said.isEmpty() && Speech.normalize(name).startsWith(said + " ");
    }

    /** "Anna Rossi" also contains "Anna": the longer name is the one that was meant. */
    private static Chat longest(List<Chat> chats) {
        int length = chats.stream().mapToInt(chat -> Speech.normalize(chat.title()).length())
                .max().orElse(0);
        return only(chats.stream()
                .filter(chat -> Speech.normalize(chat.title()).length() == length)
                .collect(Collectors.toList()));
    }

    private static Chat only(List<Chat> chats) {
        return chats.size() == 1 ? chats.get(0) : null;
    }

    static synchronized void clear() {
        chats.clear();
    }

    /** Null when only the title tells the chat apart: another one could have the same title. */
    private static String id(StatusBarNotification sbn, Mirror mirror) {
        return MirrorReader.isCertain(mirror.identity())
                ? sbn.getPackageName() + "|" + sbn.getUser().hashCode() + "|" + mirror.identity()
                : null;
    }

    /** Without a title of its own, a group would show up under the name of one member. */
    private static boolean isNamed(Notification notification, Mirror mirror) {
        NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(notification);
        return style != null && (!TextUtils.isEmpty(style.getConversationTitle())
                || (!mirror.group() && mirror.messages().stream()
                .anyMatch(message -> !message.fromUser())));
    }
}
