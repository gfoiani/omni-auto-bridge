package dev.omniautobridge;

import android.content.Context;

import java.util.List;

/**
 * Lets the driver write first. Android Auto only takes replies, so the car shows a message that
 * asks for the text, and the reply to it goes to the chosen chat.
 */
final class WriteTo {
    private static final String KEY_PREFIX = "write:";

    private WriteTo() {
    }

    static boolean isPrompt(String key) {
        return key != null && key.startsWith(KEY_PREFIX);
    }

    static String key(ChatBook.Chat chat) {
        return KEY_PREFIX + chat.id();
    }

    /** Asks what to write. Returns the chat's name, or null when it cannot be written to. */
    static String ask(Context context, String key) {
        ChatBook.Chat chat = chat(context, key);
        if (chat == null) {
            return null;
        }
        Mirror.Message question = new Mirror.Message(
                context.getString(R.string.write_prompt, chat.name()), System.currentTimeMillis(),
                context.getString(R.string.write_to, chat.name()));
        Mirror prompt = new Mirror(chat.name(), false, List.of(question), null, chat.id());
        return BridgeNotifier.postMirror(context, key, prompt, null) ? chat.name() : null;
    }

    /** Read when the answer arrives: the chat may have become unavailable in the meantime. */
    static BridgeStore.Target target(Context context, String key) {
        ChatBook.Chat chat = chat(context, key);
        return chat == null ? null : new BridgeStore.Target(chat.intent(), chat.inputs(),
                null, null, null, chat.name(), false, List.of(), chat.id());
    }

    private static ChatBook.Chat chat(Context context, String key) {
        return isPrompt(key) ? ChatBook.get(context, key.substring(KEY_PREFIX.length())) : null;
    }
}
