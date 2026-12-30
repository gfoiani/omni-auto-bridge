package dev.omniautobridge;

import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/** Delivers what the driver said: as a reply to a chat, or as the press of a button. */
public class ReplyReceiver extends BroadcastReceiver {
    private static final String TAG = "ReplyReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        Answer answer = Answer.from(intent);
        if (answer == null) {
            return;
        }
        Context app = context.getApplicationContext();
        TargetResolver.resolve(app, answer.key(), this::goAsync,
                target -> deliver(app, answer, target));
    }

    private static void deliver(Context context, Answer answer, BridgeStore.Target target) {
        if (target == null) {
            ReplyNotices.postFailure(context, answer, title(context, answer),
                    R.string.reply_not_sent, answer.isEmpty()
                            ? R.string.reply_open_app : R.string.reply_inactive);
            if (!answer.isEmpty()) {
                BridgeNotifier.cancel(context, answer.key());
            }
        } else if (target.test && !answer.isEmpty()) {
            BridgeNotifier.cancel(context, answer.key());
            BridgeNotifier.postStatus(context, R.string.test_reply_received, answer.text());
        } else if (!target.commands.isEmpty()) {
            press(context, answer, target);
        } else {
            reply(context, answer, target);
        }
    }

    private static String title(Context context, Answer answer) {
        return answer.title() != null
                ? answer.title() : BridgeNotifier.shownTitle(context, answer.key());
    }

    private static void reply(Context context, Answer answer, BridgeStore.Target target) {
        if (!target.isMeantBy(answer.identity())) {
            ReplyNotices.postFailure(context, answer, title(context, answer),
                    R.string.reply_not_sent, R.string.reply_chat_changed);
            return;
        }
        if (answer.isEmpty()) {
            // The message stays in the car, so the driver can try again.
            ReplyNotices.postFailure(context, answer, target.title,
                    R.string.reply_not_sent, R.string.reply_open_app);
            return;
        }
        if (target.intent == null || target.inputs == null) {
            ReplyNotices.postFailure(context, answer, target.title,
                    R.string.reply_unavailable, R.string.reply_unavailable_detail);
            return;
        }
        if (!send(context, target, answer.text())) {
            ReplyNotices.postFailure(context, answer, target.title,
                    R.string.reply_not_sent, R.string.reply_open_app);
            return;
        }
        BridgeNotifier.cancel(context, answer.key());
        ReplyNotices.clear(context, answer.key());
        BridgeNotifier.postStatus(context, R.string.reply_sent,
                context.getString(R.string.reply_sent_detail));
    }

    /** A button may open a gate: every doubt ends without pressing anything. */
    private static void press(Context context, Answer answer, BridgeStore.Target target) {
        if (!CarState.isConnected(context)) {
            return;
        }
        if (!target.isMeantBy(answer.identity())) {
            ReplyNotices.postAlertChanged(context, answer, target.title);
            // Read the new alert out, so that the driver knows what they would be pressing.
            // The outdated copy goes first, or it would count as already announced.
            BridgeNotifier.cancel(context, answer.key());
            BridgeStore.forgetAnnounced(answer.key());
            BridgeListener.refreshIfPossible(context);
            return;
        }
        VoiceCommand command = VoiceCommand.match(target.commands, answer.text());
        if (command == null) {
            ReplyNotices.postUnknownCommand(context, answer, target.title, target.commands);
            return;
        }
        if (!BridgeStore.takeAnswer(answer.key(), target.identity)) {
            Log.i(TAG, "This alert was already answered: nothing is pressed");
            return;
        }
        try {
            command.intent().send();
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            Log.w(TAG, "The app did not accept the button", e);
            ReplyNotices.postButtonFailure(context, answer, target.title, command.label());
            return;
        }
        BridgeNotifier.cancel(context, answer.key());
        ReplyNotices.clear(context, answer.key());
        BridgeNotifier.postStatus(context, R.string.command_sent, command.label());
    }

    private static boolean send(Context context, BridgeStore.Target target, CharSequence text) {
        Bundle bundle = new Bundle();
        for (RemoteInput input : target.inputs) {
            bundle.putCharSequence(input.getResultKey(), text);
        }
        Intent fillIn = new Intent();
        RemoteInput.addResultsToIntent(target.inputs, fillIn, bundle);
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT);
        try {
            target.intent.send(context, 0, fillIn);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            Log.w(TAG, "The app did not accept the reply", e);
            return false;
        }
    }
}
