package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Replies and messages must not be lost silently, whatever happens to the process. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ReliabilityTest {
    private static final long SETTLE_MS = 300;

    private ServiceController<BridgeListener> controller;
    private Application app;
    private NotificationManager manager;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        shadowOf(manager).setNotificationsEnabled(true);
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, true);
        AppRules.set(app, TestSupport.TELEGRAM, AppMode.MESSAGES);
    }

    @Test
    public void aFailedReplyStaysVisibleUntilTheDriverSeesIt() {
        replyToUnknownChat();

        assertEquals("the warning must not expire", 0, failedReplyNotice().getTimeoutAfter());
    }

    @Test
    public void aFailedReplyNoticeSurvivesDisconnectingTheCar() {
        replyToUnknownChat();

        BridgeNotifier.cancelAll(app); // what a disconnect does

        assertNotNull(failedReplyNotice());
    }

    @Test
    public void aMessageDroppedForLackOfPermissionIsShownOnceItIsGranted() {
        shadowOf(manager).setNotificationsEnabled(false);
        mirror("Ciao");
        manager.cancelAll(); // Robolectric may keep what Android would have dropped
        shadowOf(manager).setNotificationsEnabled(true);

        mirror("Ciao"); // Telegram reposts it unchanged

        assertEquals(1, manager.getActiveNotifications().length);
    }

    @Test
    public void unchangedChatsStayQuietAfterTheProcessIsRestarted() throws Exception {
        StatusBarNotification chat = readable(1);
        listenerWith(chat);
        TestSupport.await("copied", () -> manager.getActiveNotifications().length == 1);
        Notification shown = manager.getActiveNotifications()[0].getNotification();

        restartProcess();
        listenerWith(chat);

        TestSupport.await("chat known again", () -> Prefs.mirrorsActive(app));
        settle();
        assertSame("posted again", shown, manager.getActiveNotifications()[0].getNotification());
    }

    @Test
    public void aNewMessageIsStillAnnouncedAfterTheProcessIsRestarted() throws Exception {
        listenerWith(readable(1));
        TestSupport.await("copied", () -> manager.getActiveNotifications().length == 1);

        restartProcess();
        listenerWith(TestSupport.posted(
                TestSupport.chat(app, "Anna", "Ciao", "Ci sei?").build(), 1));

        TestSupport.await("new message shown", () -> carTexts().contains("Ci sei?"));
    }

    @Test
    public void aReplyGivenRightAfterAProcessRestartStillReachesTelegram() throws Exception {
        StatusBarNotification chat = answerable();
        listenerWith(chat);
        TestSupport.await("copied", () -> BridgeStore.get(chat.getKey()) != null);
        BridgeStore.clear(); // the service is back, but has not read the notifications yet

        reply(chat.getKey(), "Arrivo");

        TestSupport.await("reply sent", () -> TestSupport.wasBroadcast(app, "tg.REPLY"));
    }

    @Test
    public void aReplyWaitsForTheListenerWhenItIsTheOneThatRestartsTheProcess()
            throws Exception {
        allowNotificationAccess();
        StatusBarNotification chat = answerable();

        reply(chat.getKey(), "Arrivo"); // the broadcast is delivered before the service starts
        listenerWith(chat);

        TestSupport.await("reply sent", () -> TestSupport.wasBroadcast(app, "tg.REPLY"));
    }

    @Test
    public void readingInTheCarAfterAProcessRestartIsStillToldToTelegram() throws Exception {
        StatusBarNotification chat = answerable();
        listenerWith(chat);
        TestSupport.await("copied", () -> BridgeStore.get(chat.getKey()) != null);
        BridgeStore.clear();

        new MarkReadReceiver().onReceive(app,
                new Intent().putExtra(BridgeNotifier.EXTRA_KEY, chat.getKey()));

        TestSupport.await("marked as read", () -> TestSupport.wasBroadcast(app, "tg.READ"));
    }

    @Test
    public void aFailedReplyIsAnnouncedInTheCarWithTheNameOfTheChat() {
        failReplyToAnna();

        assertEquals(1, carTexts().stream().filter(text -> text.contains("Anna")).count());
    }

    @Test
    public void aFailureStillNamesTheChatAfterAProcessRestart() {
        StatusBarNotification chat = answerable();
        MirrorEngine.mirror(app, chat);
        BridgeStore.clear(); // and Telegram's notification is gone

        reply(chat.getKey(), "Arrivo");

        assertEquals(1, carTexts().stream().filter(text -> text.contains("Anna")).count());
        assertEquals("Anna", failedReplyNotice().extras.getString(Notification.EXTRA_SUB_TEXT));
    }

    @Test
    public void aChatAnsweredRightAfterARestartIsNotAnnouncedAgain() throws Exception {
        StatusBarNotification chat = answerable();
        BridgeListener listener = listenerWith(chat);
        TestSupport.await("copied", () -> carTexts().contains("Ciao"));
        BridgeStore.clear();
        reply(chat.getKey(), "Arrivo");
        TestSupport.await("copy removed", () -> !carTexts().contains("Ciao"));

        listener.onListenerConnected(); // Telegram has not removed its notification yet
        settle();

        assertFalse(carTexts().contains("Ciao"));
    }

    @Test
    public void aFailureAlertIsStillCleanedUpAfterAProcessRestart() {
        failReplyToAnna();
        BridgeStore.clear();

        BridgeNotifier.restoreAnnounced(app, Set.of());

        assertFalse(BridgeStore.isEmpty());
    }

    @Test
    public void grantingThePermissionShowsMessagesThatWereWaiting() throws Exception {
        shadowOf(manager).setNotificationsEnabled(false);
        listenerWith(readable(1));
        settle();
        shadowOf(manager).setNotificationsEnabled(true);

        Robolectric.buildActivity(MainActivity.class).setup(); // back from the settings

        TestSupport.await("waiting message shown", () -> carTexts().contains("Ciao"));
    }

    @Test
    public void readingTheFailureAlertDoesNotMarkTheChatAsRead() {
        failReplyToAnna();
        String alert = Arrays.stream(manager.getActiveNotifications())
                .filter(n -> carText(n.getNotification()).contains("Anna"))
                .findFirst().orElseThrow().getTag();

        new MarkReadReceiver().onReceive(app,
                new Intent().putExtra(BridgeNotifier.EXTRA_KEY, alert));

        assertFalse(TestSupport.wasBroadcast(app, "tg.READ"));
        assertEquals(0, carTexts().stream().filter(text -> text.contains("Anna")).count());
    }

    @Test
    public void aSuccessfulRetryRemovesTheFailureNotices() {
        failReplyToAnna();
        assertNotNull(failedReplyNotice());

        MirrorEngine.mirror(app, answerable()); // Telegram offers a working reply again
        reply(answerable().getKey(), "Arrivo");

        assertTrue(TestSupport.wasBroadcast(app, "tg.REPLY"));
        assertNull(failedReplyNotice());
        assertEquals(0, manager.getActiveNotifications().length - statusCount());
    }

    @Test
    public void aReplyThatWasNotUnderstoodLeavesTheMessageInTheCar() {
        mirror("Ciao");

        reply(manager.getActiveNotifications()[0].getTag(), "");

        assertTrue(carTexts().contains("Ciao"));
        assertNotNull("the driver is told", failedReplyNotice());
    }

    @Test
    public void oneUnreadableNotificationDoesNotCrashTheApp() throws Exception {
        AtomicReference<Throwable> crash = new AtomicReference<>();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> crash.set(error));
        BridgeListener listener = listenerWith();
        try {
            listener.onNotificationPosted(unreadable(1));
            listener.onNotificationPosted(readable(2));
            TestSupport.await("good message copied",
                    () -> manager.getActiveNotifications().length == 1);
            assertNull(crash.get());
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous);
        }
    }

    @Test
    public void oneUnreadableNotificationDoesNotHideTheOthersOnConnect() throws Exception {
        listenerWith(unreadable(1), readable(2));

        TestSupport.await("good message copied",
                () -> manager.getActiveNotifications().length == 1);
    }

    @Test
    @Config(sdk = 34, qualifiers = "it")
    public void textShownInTheCarFollowsThePhoneLanguage() {
        MirrorEngine.mirror(app, TestSupport.posted(new NotificationCompat.Builder(app, "telegram")
                .setSmallIcon(R.drawable.ic_stat_message).setContentTitle("Anna").build(), 1));

        Notification copy = manager.getActiveNotifications()[0].getNotification();
        assertNotEquals("New message", NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(copy).getMessages().get(0)
                .getText().toString());
        for (NotificationCompat.Action action : NotificationCompat.getInvisibleActions(copy)) {
            assertNotEquals("Reply", action.getTitle().toString());
            assertNotEquals("Mark as read", action.getTitle().toString());
        }
    }

    @After
    public void tearDown() throws Exception {
        stopListener();
    }

    /** Starts the listener service with these Telegram notifications already on the phone. */
    private BridgeListener listenerWith(StatusBarNotification... active) {
        controller = Robolectric.buildService(BridgeListener.class);
        for (StatusBarNotification notification : active) {
            shadowOf(controller.get()).addActiveNotification(notification);
        }
        controller.create();
        controller.get().onListenerConnected();
        return controller.get();
    }

    private void stopListener() throws InterruptedException {
        if (controller != null) {
            ExecutorService worker = controller.get().worker;
            controller.destroy();
            controller = null;
            // A dead process does nothing more. Here its thread would live on and post again.
            assertTrue("worker stopped", worker.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    /** Static state and the service are lost; what is on screen is not. */
    private void restartProcess() throws InterruptedException {
        stopListener();
        BridgeStore.clear();
        Prefs.setMirrorsActive(app, false);
    }

    private void allowNotificationAccess() {
        Settings.Secure.putString(app.getContentResolver(), "enabled_notification_listeners",
                app.getPackageName() + "/a.B");
    }

    private static void settle() throws InterruptedException {
        Thread.sleep(SETTLE_MS); // proves that nothing else happens
    }

    private List<String> carTexts() {
        List<String> texts = new ArrayList<>();
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            texts.add(carText(copy.getNotification()));
        }
        return texts;
    }

    /** The latest message the car shows for this notification, or "" if it is not a copy. */
    private static String carText(Notification notification) {
        NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(notification);
        return style == null ? "" : style.getMessages().get(style.getMessages().size() - 1)
                .getText().toString();
    }

    private long statusCount() {
        return Arrays.stream(manager.getActiveNotifications())
                .filter(n -> BridgeNotifier.CHANNEL_STATUS
                        .equals(n.getNotification().getChannelId())).count();
    }

    private void failReplyToAnna() {
        StatusBarNotification chat = answerable();
        MirrorEngine.mirror(app, chat);
        BridgeStore.get(chat.getKey()).intent.cancel();
        reply(chat.getKey(), "Arrivo");
    }

    private StatusBarNotification answerable() {
        return TestSupport.posted(TestSupport.chat(app, "Anna", "Ciao")
                .addAction(replyAction())
                .addAction(new NotificationCompat.Action.Builder(0, "Read",
                        TestSupport.broadcast(app, "tg.READ"))
                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                        .build())
                .build(), 1);
    }

    private void mirror(String text) {
        MirrorEngine.mirror(app,
                TestSupport.posted(TestSupport.chat(app, "Anna", text).build(), 1));
    }

    private StatusBarNotification readable(int id) {
        return TestSupport.posted(TestSupport.chat(app, "Anna", "Ciao").build(), id);
    }

    /** Stands for anything that makes mirroring throw. */
    private StatusBarNotification unreadable(int id) {
        Notification notification = TestSupport.chat(app, "Marco", "Ciao").build();
        notification.actions = new Notification.Action[]{null};
        return TestSupport.posted(notification, id);
    }

    private NotificationCompat.Action replyAction() {
        return new NotificationCompat.Action.Builder(0, "Reply",
                TestSupport.broadcast(app, "tg.REPLY"))
                .addRemoteInput(new androidx.core.app.RemoteInput.Builder("extra_voice_reply")
                        .build())
                .build();
    }

    private void replyToUnknownChat() {
        reply("unknown", "Arrivo");
    }

    private void reply(String key, String text) {
        Intent intent = new Intent().putExtra(BridgeNotifier.EXTRA_KEY, key);
        Bundle results = new Bundle();
        results.putCharSequence(BridgeNotifier.KEY_REPLY, text);
        androidx.core.app.RemoteInput.addResultsToIntent(new androidx.core.app.RemoteInput[]{
                new androidx.core.app.RemoteInput.Builder(BridgeNotifier.KEY_REPLY).build()
        }, intent, results);
        new ReplyReceiver().onReceive(app, intent);
    }

    private Notification failedReplyNotice() {
        String title = app.getString(R.string.reply_not_sent);
        return shadowOf(manager).getAllNotifications().stream()
                .filter(n -> title.equals(n.extras.getString(Notification.EXTRA_TITLE)))
                .findFirst().orElse(null);
    }
}
