package dev.omniautobridge;

import java.util.List;

/**
 * What the car shows for one notification. Two equal mirrors would be announced identically.
 *
 * @param source   the name of the app it comes from, or null when there is no need to say it
 * @param identity what an answer to it refers to: the chat, or the exact alert. Apps may reuse a
 *                 notification for something else while the driver is still answering.
 */
record Mirror(String title, boolean group, List<Message> messages, String source,
              String identity) {
    /** @param fromUser whether the user wrote it, for example from another device */
    record Message(String text, long when, String sender, boolean fromUser) {
        Message(String text, long when, String sender) {
            this(text, when, sender, false);
        }
    }

    Mirror {
        messages = List.copyOf(messages);
    }

    Mirror(String title, boolean group, List<Message> messages) {
        this(title, group, messages, null, null);
    }

    /** Adds the app's name, because every copy reaches the car under this app's icon. */
    String withSource(String name) {
        return source == null || source.equals(name) ? name : name + " (" + source + ")";
    }

    boolean endsWithOwnMessage() {
        return !messages.isEmpty() && messages.get(messages.size() - 1).fromUser();
    }

    /** The whole content as text, so that it can be compared after a process restart. */
    String fingerprint() {
        return toString();
    }
}
