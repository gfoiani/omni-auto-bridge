package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MirrorEngineTest {
    private static final String TELEGRAM = "org.telegram.messenger";
    private static final String TELEGRAM_REPLY = "test.telegram.REPLY";
    private static final long NOW = 1_700_000_000_000L;

    private Context context;
    private NotificationManager manager;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        manager = context.getSystemService(NotificationManager.class);
        BridgeNotifier.cancelAll(context);
    }

    @Test
    public void replyReachesTheRightChatWhenTwoContactsShareTheSameName() throws Exception {
        MirrorEngine.mirror(context, telegram(101, "Marco", "Ciao dal primo", NOW));
        Notification firstCopy = copyContaining("Ciao dal primo");
        MirrorEngine.mirror(context, telegram(202, "Marco", "Ciao dal secondo", NOW + 1));

        replyFromCar(firstCopy, "Arrivo");

        Intent sent = lastTelegramReply();
        assertNotNull("the reply must reach Telegram", sent);
        assertEquals(101, sent.getIntExtra("chat", -1));
        assertEquals("Arrivo", RemoteInput.getResultsFromIntent(sent)
                .getCharSequence("extra_voice_reply").toString());
    }

    @Test
    public void chatsWithTheSameNameGetSeparateCarCopies() {
        MirrorEngine.mirror(context, telegram(101, "Marco", "uno", NOW));
        MirrorEngine.mirror(context, telegram(202, "Marco", "due", NOW + 1));

        assertEquals(2, copies().size());
    }

    @Test
    public void unchangedNotificationIsNotAnnouncedAgain() {
        MirrorEngine.mirror(context, telegram(101, "Anna", "Ciao", NOW));
        manager.cancelAll(); // makes a second post observable

        MirrorEngine.mirror(context, telegram(101, "Anna", "Ciao", NOW));

        assertEquals(0, copies().size());
    }

    @Test
    public void newMessageInTheSameChatIsAnnounced() {
        MirrorEngine.mirror(context, telegram(101, "Anna", "Ciao", NOW));
        manager.cancelAll();

        MirrorEngine.mirror(context, telegram(101, "Anna", "Ci sei?", NOW + 1));

        assertEquals(1, copies().size());
        assertNotNull(copyContaining("Ci sei?"));
    }

    @Test
    public void carCopyCarriesTheReplyAndMarkAsReadActionsAndroidAutoRequires() {
        MirrorEngine.mirror(context, telegram(101, "Anna", "Ciao", NOW));

        List<Integer> semantics = new ArrayList<>();
        for (NotificationCompat.Action action
                : NotificationCompat.getInvisibleActions(copies().get(0))) {
            semantics.add(action.getSemanticAction());
        }

        assertTrue(semantics.contains(NotificationCompat.Action.SEMANTIC_ACTION_REPLY));
        assertTrue(semantics.contains(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ));
    }

    @Test
    public void replyStillWorksAfterTheMessageWasMarkedAsRead() throws Exception {
        MirrorEngine.mirror(context, telegram(101, "Anna", "Ciao", NOW));
        Notification copy = copies().get(0);
        Intent read = new Intent().putExtra(BridgeNotifier.EXTRA_KEY, keyOf(101));
        new MarkReadReceiver().onReceive(context, read);

        replyFromCar(copy, "Ok");

        assertNotNull(lastTelegramReply());
    }

    /** Same shape Telegram 13.4.6 posts: MessagingStyle, mutable reply, one id per chat. */
    private StatusBarNotification telegram(int chat, String name, String text, long when) {
        Intent intent = new Intent(TELEGRAM_REPLY).setPackage(context.getPackageName())
                .putExtra("chat", chat);
        PendingIntent pending = PendingIntent.getBroadcast(context, chat, intent,
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Action reply = new NotificationCompat.Action.Builder(0, "Reply", pending)
                .addRemoteInput(new androidx.core.app.RemoteInput.Builder("extra_voice_reply")
                        .setLabel("Reply").build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .build();
        Person person = new Person.Builder().setName(name).build();
        Notification notification = new NotificationCompat.Builder(context, "telegram")
                .setSmallIcon(R.drawable.ic_stat_message)
                .setStyle(new NotificationCompat.MessagingStyle(
                        new Person.Builder().setName("Io").build()).addMessage(text, when, person))
                .setWhen(when)
                .addAction(reply)
                .build();
        return new StatusBarNotification(TELEGRAM, TELEGRAM, chat, null, Process.myUid(), 0, 0,
                notification, Process.myUserHandle(), when);
    }

    private String keyOf(int chat) {
        return telegram(chat, "x", "x", NOW).getKey();
    }

    private List<Notification> copies() {
        return shadowOf(manager).getAllNotifications();
    }

    private Notification copyContaining(String text) {
        for (Notification copy : copies()) {
            NotificationCompat.MessagingStyle style =
                    NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(copy);
            for (NotificationCompat.MessagingStyle.Message message : style.getMessages()) {
                if (text.contentEquals(message.getText())) {
                    return copy;
                }
            }
        }
        return null;
    }

    private void replyFromCar(Notification copy, String text) {
        for (NotificationCompat.Action action : NotificationCompat.getInvisibleActions(copy)) {
            if (action.getSemanticAction() != NotificationCompat.Action.SEMANTIC_ACTION_REPLY) {
                continue;
            }
            Intent intent = new Intent(shadowOf(action.getActionIntent()).getSavedIntent());
            Bundle results = new Bundle();
            results.putCharSequence(BridgeNotifier.KEY_REPLY, text);
            androidx.core.app.RemoteInput.addResultsToIntent(
                    action.getRemoteInputs(), intent, results);
            new ReplyReceiver().onReceive(context, intent);
        }
    }

    private Intent lastTelegramReply() {
        Intent found = null;
        for (Intent intent : shadowOf((android.app.Application) context).getBroadcastIntents()) {
            if (TELEGRAM_REPLY.equals(intent.getAction())) {
                found = intent;
            }
        }
        return found;
    }
}
