package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What the car copy says, and what the car's actions relay to Telegram. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MirrorContentTest {
    private static final int CHAT = 7;

    private Application app;
    private NotificationManager manager;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        shadowOf(manager).setNotificationsEnabled(true);
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, true);
    }

    @Test
    public void groupCopiesKeepTheGroupNameAndWhoWrote() {
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Io").build())
                .setConversationTitle("Famiglia").setGroupConversation(true)
                .addMessage("Cena?", 1L, new Person.Builder().setName("Anna").build());

        mirror(plain().setStyle(style));

        assertEquals("Famiglia", copy().getConversationTitle().toString());
        assertTrue(copy().isGroupConversation());
        assertEquals("Anna", copy().getMessages().get(0).getPerson().getName().toString());
    }

    @Test
    public void longChatsKeepTheSixMostRecentMessages() {
        mirror(TestSupport.chat(app, "Anna", "1", "2", "3", "4", "5", "6", "7", "8"));

        assertEquals(6, copy().getMessages().size());
        assertEquals("3", copy().getMessages().get(0).getText().toString());
        assertEquals("8", copy().getMessages().get(5).getText().toString());
    }

    @Test
    public void notificationsWithoutMessagingStyleUseTheirTitleAndFullText() {
        mirror(plain().setContentTitle("Anna").setContentText("Testo bre…")
                .setStyle(new NotificationCompat.BigTextStyle().bigText("Testo breve ma intero")));

        NotificationCompat.MessagingStyle.Message message = copy().getMessages().get(0);
        assertEquals("Testo breve ma intero", message.getText().toString());
        assertEquals("Anna", message.getPerson().getName().toString());
    }

    @Test
    public void notificationsWithoutAnySenderAreAttributedToTheirApp() {
        TestSupport.install(app, TestSupport.TELEGRAM, "Telegram");
        mirror(plain().setContentText("Ciao"));

        assertEquals("Telegram",
                copy().getMessages().get(0).getPerson().getName().toString());
    }

    @Test
    public void theChatPictureIsShownInTheCar() {
        Bitmap picture = Bitmap.createBitmap(3, 5, Bitmap.Config.ARGB_8888);

        mirror(TestSupport.chat(app, "Anna", "Ciao").setLargeIcon(picture));

        Bitmap shown = ((android.graphics.drawable.BitmapDrawable) onlyCopy().getLargeIcon()
                .loadDrawable(app)).getBitmap();
        assertEquals(3, shown.getWidth());
        assertEquals(5, shown.getHeight());
    }

    @Test
    public void telegramsMarkAsReadActionIsRelayedFromTheCar() {
        mirror(TestSupport.chat(app, "Anna", "Ciao").addAction(
                new NotificationCompat.Action.Builder(0, "Read",
                        TestSupport.broadcast(app, "tg.READ"))
                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                        .build()));

        new MarkReadReceiver().onReceive(app, withKey());

        assertTrue(TestSupport.wasBroadcast(app, "tg.READ"));
    }

    @Test
    public void aChatThatStopsAcceptingRepliesForgetsItsOldReplyTarget() {
        mirror(TestSupport.chat(app, "Anna", "Ciao").addAction(replyAction()));
        assertNotNull(BridgeStore.get(key()));

        mirror(TestSupport.chat(app, "Anna", "Ciao"));

        assertNull(BridgeStore.get(key()));
    }

    @Test
    public void anEmptyReplyIsNeverSentToTelegram() {
        mirror(TestSupport.chat(app, "Anna", "Ciao").addAction(replyAction()));

        reply("");

        assertFalse(TestSupport.wasBroadcast(app, "tg.REPLY"));
    }

    @Test
    public void aReplyTelegramNoLongerAcceptsIsReportedAsNotSent() {
        mirror(TestSupport.chat(app, "Anna", "Ciao").addAction(replyAction()));
        BridgeStore.get(key()).intent.cancel();

        reply("Arrivo");

        assertEquals(app.getString(R.string.reply_not_sent), status().extras
                .getString(Notification.EXTRA_TITLE));
    }

    private NotificationCompat.Builder plain() {
        return new NotificationCompat.Builder(app, "telegram")
                .setSmallIcon(R.drawable.ic_stat_message).setWhen(1L);
    }

    private NotificationCompat.Action replyAction() {
        return new NotificationCompat.Action.Builder(0, "Reply",
                TestSupport.broadcast(app, "tg.REPLY"))
                .addRemoteInput(new androidx.core.app.RemoteInput.Builder("extra_voice_reply")
                        .build())
                .build();
    }

    private void mirror(NotificationCompat.Builder builder) {
        MirrorEngine.mirror(app, TestSupport.posted(builder.build(), CHAT));
    }

    private String key() {
        return TestSupport.posted(new Notification(), CHAT).getKey();
    }

    private Intent withKey() {
        return new Intent().putExtra(BridgeNotifier.EXTRA_KEY, key());
    }

    private void reply(String text) {
        Intent intent = withKey();
        Bundle results = new Bundle();
        results.putCharSequence(BridgeNotifier.KEY_REPLY, text);
        androidx.core.app.RemoteInput.addResultsToIntent(new androidx.core.app.RemoteInput[]{
                new androidx.core.app.RemoteInput.Builder(BridgeNotifier.KEY_REPLY).build()
        }, intent, results);
        new ReplyReceiver().onReceive(app, intent);
    }

    private Notification onlyCopy() {
        assertEquals(1, manager.getActiveNotifications().length);
        return manager.getActiveNotifications()[0].getNotification();
    }

    private NotificationCompat.MessagingStyle copy() {
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(onlyCopy());
    }

    private Notification status() {
        return shadowOf(manager).getAllNotifications().stream()
                .filter(n -> BridgeNotifier.CHANNEL_STATUS.equals(n.getChannelId()))
                .findFirst().orElseThrow();
    }
}
