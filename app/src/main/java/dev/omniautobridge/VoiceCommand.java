package dev.omniautobridge;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.os.Build;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** A notification button the driver can press by saying its label. */
record VoiceCommand(String label, PendingIntent intent) {

    /** The buttons that work without looking at the phone, in the order the app shows them. */
    static List<VoiceCommand> readAll(Notification notification) {
        List<VoiceCommand> commands = new ArrayList<>();
        if (notification.actions == null) {
            return commands;
        }
        for (Notification.Action action : notification.actions) {
            if (canBeSpoken(action)) {
                commands.add(new VoiceCommand(action.title.toString().trim(), action.actionIntent));
            }
        }
        return List.copyOf(commands);
    }

    /**
     * Finds the button the driver asked for. The answer must be a label or its first words, and
     * must fit one button only: a button may open a gate, so a guess is worse than asking again.
     */
    static VoiceCommand match(List<VoiceCommand> commands, CharSequence spoken) {
        String answer = normalize(spoken);
        if (answer.isEmpty()) {
            return null;
        }
        List<VoiceCommand> exact = commands.stream()
                .filter(command -> normalize(command.label).equals(answer)).collect(Collectors.toList());
        if (!exact.isEmpty()) {
            return exact.size() == 1 ? exact.get(0) : null;
        }
        List<VoiceCommand> beginning = commands.stream()
                .filter(command -> normalize(command.label).startsWith(answer + " ")).collect(Collectors.toList());
        return beginning.size() == 1 ? beginning.get(0) : null;
    }

    static String labels(List<VoiceCommand> commands) {
        return commands.stream().map(VoiceCommand::label).collect(Collectors.joining(", "));
    }

    private static boolean canBeSpoken(Notification.Action action) {
        RemoteInput[] inputs = action.getRemoteInputs();
        if (action.actionIntent == null || (inputs != null && inputs.length > 0)
                || normalize(action.title).isEmpty()) {
            return false;
        }
        // Sending the intent skips the unlock Android would ask for: never offer these buttons.
        // Buttons that open a screen are useless while driving. Older versions tell neither.
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && !action.isAuthenticationRequired() && !action.actionIntent.isActivity();
    }

    /** Lower case, without accents, punctuation or emoji, with single spaces. */
    private static String normalize(CharSequence text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text.toString().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }
}
