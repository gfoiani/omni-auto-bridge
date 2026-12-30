package dev.omniautobridge;

import android.content.Intent;
import android.os.Bundle;

import androidx.core.app.RemoteInput;

/**
 * What the driver said, and what they were answering.
 *
 * @param key      the notification it is about, also when answering a failure alert
 * @param identity see {@link Mirror#identity()}; null when unknown
 * @param title    the chat's name as the driver heard it; null when unknown
 */
record Answer(String key, String identity, String title, CharSequence text) {

    /** Returns null when the intent does not say what it is about. */
    static Answer from(Intent intent) {
        String key = intent.getStringExtra(BridgeNotifier.EXTRA_KEY);
        if (key == null) {
            return null;
        }
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        return new Answer(ReplyNotices.chatKey(key),
                intent.getStringExtra(BridgeNotifier.EXTRA_IDENTITY),
                // A failure alert carries this app's name instead.
                ReplyNotices.isAlert(key) ? null
                        : intent.getStringExtra(BridgeNotifier.EXTRA_TITLE),
                results == null ? null : results.getCharSequence(BridgeNotifier.KEY_REPLY));
    }

    boolean isEmpty() {
        return text == null || text.length() == 0;
    }
}
