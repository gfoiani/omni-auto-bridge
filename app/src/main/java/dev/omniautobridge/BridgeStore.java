package dev.omniautobridge;

import android.app.PendingIntent;
import android.app.RemoteInput;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class BridgeStore {
    static final class Target {
        final PendingIntent intent;
        final RemoteInput[] inputs;
        final PendingIntent readIntent;
        final PendingIntent deleteIntent;
        final String notificationKey;
        final String title;
        final boolean test;
        /** Buttons that can be pressed by voice; empty for chats. */
        final List<VoiceCommand> commands;
        /** See {@link Mirror#identity()}. */
        final String identity;

        Target(PendingIntent intent, RemoteInput[] inputs, PendingIntent readIntent,
               PendingIntent deleteIntent, String notificationKey, String title,
               boolean test) {
            this(intent, inputs, readIntent, deleteIntent, notificationKey, title, test, List.of(), null);
        }

        Target(PendingIntent intent, RemoteInput[] inputs, PendingIntent readIntent,
               PendingIntent deleteIntent, String notificationKey, String title,
               boolean test, List<VoiceCommand> commands, String identity) {
            this.intent = intent;
            this.inputs = inputs;
            this.readIntent = readIntent;
            this.deleteIntent = deleteIntent;
            this.notificationKey = notificationKey;
            this.title = title;
            this.test = test;
            this.commands = List.copyOf(commands);
            this.identity = identity;
        }

        /** Whether an answer given to this identity is meant for this target. */
        boolean isMeantBy(String answeredIdentity) {
            return identity == null || answeredIdentity == null
                    ? commands.isEmpty() : identity.equals(answeredIdentity);
        }
    }

    // Reply/mark-read targets are kept per conversation. They deliberately survive the
    // cancellation of the car copy so a reply to a still-visible car notification can still
    // reach the app after it has updated or removed its own notification.
    private static final Map<String, Target> targets = new ConcurrentHashMap<>();

    // Which conversation mirrors are currently posted (for the cleanup alarm / disconnect).
    private static final Set<String> activeMirrors = ConcurrentHashMap.newKeySet();

    // What was last announced per chat, so that an unchanged repost stays quiet.
    private static final Map<String, String> announced = new ConcurrentHashMap<>();

    /** An alert that was read out. Its buttons can be pressed once. */
    private record Question(String identity, boolean answered) {
    }

    private static final Map<String, Question> questions = new ConcurrentHashMap<>();

    private BridgeStore() {
    }

    static void put(String key, Target target) {
        targets.put(key, target);
    }

    static Target get(String key) {
        return targets.get(key);
    }

    static void remove(String key) {
        targets.remove(key);
    }

    /**
     * Buttons lose their meaning with their notification: a door must not open because of an
     * answer to an old ring. Reply targets stay, see above.
     */
    static void forgetCommands(String key) {
        questions.remove(key);
        targets.computeIfPresent(key, (k, target) -> target.commands.isEmpty() ? target : null);
    }

    /** The alert was just read out: its buttons can be pressed. */
    static void ask(String key, String identity) {
        questions.put(key, new Question(identity, false));
    }

    /** After a restart, an alert still shown in the car can be answered, unless it already was. */
    static void askAgain(String key, String identity) {
        questions.putIfAbsent(key, new Question(identity, false));
    }

    /** Uses up the alert's only answer. Returns false when there is none left. */
    static boolean takeAnswer(String key, String identity) {
        return questions.replace(key, new Question(identity, false), new Question(identity, true));
    }

    static void addMirror(String key) {
        activeMirrors.add(key);
    }

    static void removeMirror(String key) {
        activeMirrors.remove(key);
    }

    static boolean isAlreadyAnnounced(String key, String fingerprint) {
        return fingerprint.equals(announced.get(key));
    }

    static boolean wasAnnounced(String key) {
        return announced.containsKey(key);
    }

    static void markAnnounced(String key, String fingerprint) {
        announced.put(key, fingerprint);
    }

    static void forgetAnnounced(String key) {
        announced.remove(key);
    }

    static Set<String> mirrorKeys() {
        return Set.copyOf(activeMirrors);
    }

    static boolean isEmpty() {
        return activeMirrors.isEmpty();
    }

    static void clear() {
        targets.clear();
        activeMirrors.clear();
        announced.clear();
        questions.clear();
    }
}
