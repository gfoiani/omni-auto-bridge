package dev.omniautobridge;

import java.text.Normalizer;
import java.util.Locale;

/** Makes what was said comparable with what an app wrote. */
final class Speech {
    private Speech() {
    }

    /** Lower case, without accents, punctuation or emoji, with single spaces. */
    static String normalize(CharSequence text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text.toString().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }
}
