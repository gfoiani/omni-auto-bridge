package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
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
import java.util.List;
import java.util.concurrent.TimeUnit;

/** What each chosen app brings to the car, and how its buttons are pressed by voice. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AlertsTest {
    private static final String DOOR = "com.example.door";

    private Application app;
    private NotificationManager manager;
    private ServiceController<BridgeListener> controller;
    private BridgeListener listener;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        shadowOf(manager).setNotificationsEnabled(true);
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, true);
        TestSupport.install(app, DOOR, "Citofono");
        controller = Robolectric.buildService(BridgeListener.class).create();
        listener = controller.get();
    }

    @After
    public void tearDown() {
        controller.destroy();
    }

    @Test
    public void nothingReachesTheCarFromAppsThatWereNotChosen() throws Exception {
        post(door(1));
        post(chat(2, "Anna", "Ciao"));

        assertEquals(List.of(), carTexts());
    }

    @Test
    public void messagesModeLeavesOtherAlertsOnThePhone() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);

        post(door(1));
        post(chat(2, "Anna", "Ciao"));

        assertEquals(List.of("Ciao"), carTexts());
    }

    @Test
    public void anAlertSaysWhatHappenedAndWhichButtonsCanBeSpoken() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);

        post(door(1));

        String text = carTexts().get(0);
        assertTrue(text, text.contains("Ingresso"));
        assertTrue(text, text.contains("Qualcuno alla porta"));
        assertTrue(text, text.contains("Apri, Ignora"));
        assertEquals("Citofono", senders().get(0));
    }

    @Test
    public void sayingAButtonPressesOnlyThatButton() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));

        answer(copyWith("porta"), "apri");

        assertTrue(TestSupport.wasBroadcast(app, "door.OPEN"));
        assertFalse(TestSupport.wasBroadcast(app, "door.IGNORE"));
        assertEquals(List.of(), carTexts());
    }

    @Test
    public void anUnknownAnswerPressesNothingAndRepeatsTheChoices() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));

        answer(copyWith("porta"), "chi è?");

        assertFalse(TestSupport.wasBroadcast(app, "door.OPEN"));
        assertEquals(2, carTexts().stream().filter(text -> text.contains("Apri, Ignora")).count());
    }

    @Test
    public void aButtonOfANotificationThatIsGoneCannotBePressed() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        Notification copy = copyWith("porta");
        listener.onNotificationRemoved(door(1));
        settle();

        assertNull(BridgeStore.get(door(1).getKey()));
        answer(copy, "apri");

        assertFalse(TestSupport.wasBroadcast(app, "door.OPEN"));
    }

    @Test
    public void silentUpdatesAreNotAnnouncedAgain() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(alert(1, "Lavatrice", "10 minuti"));
        post(alert(1, "Lavatrice", "9 minuti"));

        assertEquals(1, carTexts().size());
        assertTrue(carTexts().get(0).contains("10 minuti"));
    }

    @Test
    public void dismissingAnAlertInTheCarKeepsItOnThePhone() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));

        assertNull(BridgeStore.get(door(1).getKey()).notificationKey);
        assertNull(BridgeStore.get(door(1).getKey()).deleteIntent);
    }

    @Test
    public void turningAnAppOffRemovesItsCopies() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        shadowOf(listener).addActiveNotification(door(1));
        post(door(1));
        assertEquals(1, carTexts().size());

        AppRules.set(app, DOOR, AppMode.OFF);
        BridgeListener.refreshIfPossible(app);
        settle();

        assertEquals(List.of(), carTexts());
    }

    @Test
    public void messagesSayWhichAppTheyComeFrom() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);

        post(chat(1, "Anna", "Ciao"));

        assertEquals(List.of("Anna (Citofono)"), senders());
    }

    @Test
    public void yourOwnMessagesAreNotReadBackToYou() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Io").build())
                .addMessage("Ciao", 1L, new Person.Builder().setName("Anna").build())
                .addMessage("Arrivo", 2L, (Person) null);

        post(TestSupport.postedBy(DOOR, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message).setStyle(style).build(), 1));

        assertEquals(List.of(), carTexts());
    }

    @Test
    public void anAnswerNeverPressesTheButtonOfAnAlertThatReplacedTheFirst() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        Notification heard = copyWith("porta");
        StatusBarNotification gate = gate(1);
        shadowOf(listener).addActiveNotification(gate);
        post(gate); // a silent update: the driver has not heard it

        answer(heard, "apri");
        settle();

        assertEquals(0, timesPressed("door.OPEN") + timesPressed("gate.OPEN"));
        answer(copyWith("Cancello sul retro"), "apri"); // now it was read out
        assertEquals(1, timesPressed("gate.OPEN"));
    }

    @Test
    public void afterARestartAnOldCopyCannotPressTheButtonsOfANewAlert() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        Notification heard = copyWith("porta");
        BridgeStore.clear();
        shadowOf(listener).addActiveNotification(gate(1));

        answer(heard, "apri");
        TestSupport.await("answer refused", () -> carTexts().stream()
                .anyMatch(text -> text.equals(app.getString(R.string.command_changed_detail))));

        assertEquals(0, timesPressed("door.OPEN") + timesPressed("gate.OPEN"));
    }

    @Test
    public void afterARestartAnUnchangedAlertStillWorks() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        BridgeStore.clear();
        shadowOf(listener).addActiveNotification(door(1));

        answer(copyWith("porta"), "apri");

        TestSupport.await("pressed", () -> timesPressed("door.OPEN") == 1);
    }

    @Test
    public void anAlertThatBecomesAStatusLeavesTheCarWithItsButtons() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        Notification heard = copyWith("porta");

        post(TestSupport.postedBy(DOOR, doorBuilder().setOngoing(true).build(), 1));

        assertEquals(List.of(), carTexts());
        answer(heard, "apri");
        assertEquals(0, timesPressed("door.OPEN"));
    }

    @Test
    public void oneAnnouncementPressesOnlyOnce() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        shadowOf(listener).addActiveNotification(door(1));
        post(door(1));
        Notification heard = copyWith("porta");

        answer(heard, "apri");
        answer(heard, "apri");
        BridgeListener.refreshIfPossible(app);
        settle();
        answer(heard, "apri");

        assertEquals(1, timesPressed("door.OPEN"));
    }

    @Test
    public void theSameAlertRingingAgainCanBeAnsweredAgain() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        answer(copyWith("porta"), "apri");

        post(TestSupport.postedBy(DOOR, doorBuilder().setWhen(99L).build(), 1));
        answer(copyWith("porta"), "apri");

        assertEquals(2, timesPressed("door.OPEN"));
    }

    @Test
    public void turningAlertsOffDisablesTheirButtonsAtOnce() throws Exception {
        for (AppMode mode : List.of(AppMode.OFF, AppMode.MESSAGES)) {
            AppRules.set(app, DOOR, AppMode.EVERYTHING);
            shadowOf(listener).addActiveNotification(door(1));
            BridgeListener.refreshIfPossible(app);
            settle();
            Notification heard = copyWith("porta");

            AppRules.set(app, DOOR, mode);
            BridgeListener.refreshIfPossible(app);
            settle();
            assertEquals(mode.name(), List.of(), carTexts());
            answer(heard, "apri");
            TestSupport.await("refused", () -> !carTexts().isEmpty());

            assertEquals(mode.name(), 0, timesPressed("door.OPEN"));
            BridgeNotifier.cancelAll(app);
        }
    }

    @Test
    public void nothingIsPressedOnceTheCarIsDisconnected() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        Notification heard = copyWith("porta");
        TestSupport.setCarMode(app, false);

        answer(heard, "apri");

        assertEquals(0, timesPressed("door.OPEN"));
    }

    @Test
    public void theRepeatedQuestionCanBeAnswered() throws Exception {
        AppRules.set(app, DOOR, AppMode.EVERYTHING);
        post(door(1));
        answer(copyWith("porta"), "boh");

        answer(copyWith(app.getString(R.string.command_unknown_detail, "Apri, Ignora")), "apri");

        assertEquals(1, timesPressed("door.OPEN"));
        assertEquals(List.of(), carTexts());
    }

    @Test
    public void aReplyIsNotSentToAnotherChatThatReusedTheNotification() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(answerable("Anna", null, 1));
        Notification anna = copyWith("Ciao");
        post(answerable("Marco", null, 1));

        answer(anna, "Ti amo");

        assertEquals(0, timesPressed("chat.REPLY"));
        assertTrue(carTexts().stream().anyMatch(text -> text.contains("Anna")));
    }

    @Test
    public void chatsWhoseNamesDifferOnlyByANumberAreNotConfused() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(answerable("Alex (1)", null, 1));
        Notification first = copyWith("Ciao");
        post(answerable("Alex (2)", null, 1));

        answer(first, "Arrivo");

        assertEquals(0, timesPressed("chat.REPLY"));
    }

    @Test
    public void contactsWithTheSameNameAreToldApartByTheirKey() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(answerable(new Person.Builder().setName("Marco").setKey("a").build(), null, 1));
        Notification first = copyWith("Ciao");
        post(answerable(new Person.Builder().setName("Marco").setKey("b").build(), null, 1));

        answer(first, "Arrivo");

        assertEquals(0, timesPressed("chat.REPLY"));
    }

    @Test
    public void aReplyThatNeedsAnUnlockedPhoneIsShownButNeverSent() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        NotificationCompat.Action locked = new NotificationCompat.Action.Builder(0, "Rispondi",
                TestSupport.broadcast(app, "chat.REPLY")).setAuthenticationRequired(true)
                .addRemoteInput(new androidx.core.app.RemoteInput.Builder("t").build()).build();
        NotificationCompat.Action read = new NotificationCompat.Action.Builder(0, "Letto",
                TestSupport.broadcast(app, "chat.READ")).setAuthenticationRequired(true)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).build();
        StatusBarNotification chat = TestSupport.postedBy(DOOR,
                new NotificationCompat.Builder(app, "c").setSmallIcon(R.drawable.ic_stat_message)
                        .setContentTitle("Banca").setContentText("Confermi?")
                        .addAction(locked).addAction(read).build(), 1);
        post(chat); // still a message, although it has no other sign of being one

        answer(copyWith("Confermi?"), "sì");
        new MarkReadReceiver().onReceive(app,
                new Intent().putExtra(BridgeNotifier.EXTRA_KEY, chat.getKey()));

        assertEquals(0, timesPressed("chat.REPLY") + timesPressed("chat.READ"));
    }

    @Test
    public void moreMessagesInTheSameChatDoNotBlockTheReply() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(answerable("Anna", "Famiglia", 1));
        Notification copy = copyWith("Ciao");
        post(answerable("Marco", "Famiglia", 1));

        answer(copy, "Arrivo");

        assertEquals(1, timesPressed("chat.REPLY"));
    }

    @Test
    public void aChatWithAShortcutIsRecognizedEvenIfItsTitleChanges() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(withShortcut(answerable("Anna", "Famiglia", 1), "family"));
        Notification copy = copyWith("Ciao");
        post(withShortcut(answerable("Marco", "Famiglia (2 messaggi)", 1), "family"));

        answer(copy, "Arrivo");

        assertEquals(1, timesPressed("chat.REPLY"));
    }

    @Test
    public void withoutAShortcutAChangedTitleMayBeAnotherChat() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        post(answerable("Anna", "Classe (2 A)", 1));
        Notification copy = copyWith("Ciao");
        post(answerable("Anna", "Classe (3 A)", 1));

        answer(copy, "Arrivo");

        assertEquals(0, timesPressed("chat.REPLY"));
    }

    @Test
    public void aPrivateReplyDoesNotReachAnUntitledGroupWithTheSamePerson() throws Exception {
        AppRules.set(app, DOOR, AppMode.MESSAGES);
        Person anna = new Person.Builder().setName("Anna").setKey("a").build();
        post(answerable(anna, null, 1));
        Notification direct = copyWith("Ciao");
        post(untitledGroup(anna, "Ciao a tutti"));
        Notification firstGroup = copyWith("Ciao a tutti");

        answer(direct, "Ti amo");
        post(untitledGroup(anna, "Altro gruppo"));
        answer(firstGroup, "Arrivo");

        assertEquals(0, timesPressed("chat.REPLY"));
    }

    private void post(StatusBarNotification sbn) throws Exception {
        listener.onNotificationPosted(sbn);
        settle();
    }

    /** Waits until the listener has handled everything it was given. */
    private void settle() throws Exception {
        listener.worker.submit(() -> { }).get(5, TimeUnit.SECONDS);
    }

    private StatusBarNotification door(int id) {
        return TestSupport.postedBy(DOOR, doorBuilder().build(), id);
    }

    private NotificationCompat.Builder doorBuilder() {
        return new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message).setWhen(5L)
                .setContentTitle("Ingresso").setContentText("Qualcuno alla porta")
                .addAction(0, "Apri", TestSupport.broadcast(app, "door.OPEN"))
                .addAction(0, "Ignora", TestSupport.broadcast(app, "door.IGNORE"));
    }

    private StatusBarNotification gate(int id) {
        return TestSupport.postedBy(DOOR, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message).setWhen(6L).setOnlyAlertOnce(true)
                .setContentTitle("Cancello sul retro").setContentText("Qualcuno al cancello")
                .addAction(0, "Apri", TestSupport.broadcast(app, "gate.OPEN")).build(), id);
    }

    private StatusBarNotification withShortcut(StatusBarNotification sbn, String shortcut) {
        return TestSupport.postedBy(DOOR, Notification.Builder
                .recoverBuilder(app, sbn.getNotification()).setShortcutId(shortcut).build(),
                sbn.getId());
    }

    private StatusBarNotification untitledGroup(Person sender, String text) {
        return TestSupport.postedBy(DOOR, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message)
                .setStyle(new NotificationCompat.MessagingStyle(
                        new Person.Builder().setName("Io").build())
                        .setGroupConversation(true).addMessage(text, 1L, sender))
                .addAction(new NotificationCompat.Action.Builder(0, "Rispondi",
                        TestSupport.broadcast(app, "chat.REPLY")).addRemoteInput(
                        new androidx.core.app.RemoteInput.Builder("t").build()).build())
                .build(), 1);
    }

    private StatusBarNotification answerable(String sender, String group, int id) {
        return answerable(new Person.Builder().setName(sender).build(), group, id);
    }

    private StatusBarNotification answerable(Person sender, String group, int id) {
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Io").build())
                .setConversationTitle(group).setGroupConversation(group != null)
                .addMessage("Ciao", 1L, sender);
        return TestSupport.postedBy(DOOR, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message).setStyle(style)
                .addAction(new NotificationCompat.Action.Builder(0, "Rispondi",
                        TestSupport.broadcast(app, "chat.REPLY")).addRemoteInput(
                        new androidx.core.app.RemoteInput.Builder("t").build()).build())
                .build(), id);
    }

    private StatusBarNotification alert(int id, String title, String text) {
        return TestSupport.postedBy(DOOR, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message).setOnlyAlertOnce(true)
                .setContentTitle(title).setContentText(text).build(), id);
    }

    private StatusBarNotification chat(int id, String sender, String text) {
        return TestSupport.postedBy(DOOR, TestSupport.chat(app, sender, text).build(), id);
    }

    private List<NotificationCompat.MessagingStyle.Message> carMessages() {
        List<NotificationCompat.MessagingStyle.Message> messages = new ArrayList<>();
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle
                    .extractMessagingStyleFromNotification(copy.getNotification());
            if (style != null) {
                messages.addAll(style.getMessages());
            }
        }
        return messages;
    }

    private List<String> carTexts() {
        return carMessages().stream().map(message -> message.getText().toString()).toList();
    }

    private List<String> senders() {
        return carMessages().stream().map(m -> m.getPerson().getName().toString()).toList();
    }

    /** Answers a copy the way Android Auto does: through the reply action it carries. */
    private void answer(Notification copy, String text) {
        NotificationCompat.Action reply = NotificationCompat.getInvisibleActions(copy).stream()
                .filter(action -> action.getSemanticAction()
                        == NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .findFirst().orElseThrow();
        Intent intent = new Intent(shadowOf(reply.getActionIntent()).getSavedIntent());
        Bundle results = new Bundle();
        results.putCharSequence(BridgeNotifier.KEY_REPLY, text);
        androidx.core.app.RemoteInput.addResultsToIntent(reply.getRemoteInputs(), intent, results);
        new ReplyReceiver().onReceive(app, intent);
    }

    private Notification copyWith(String text) {
        for (StatusBarNotification copy : manager.getActiveNotifications()) {
            NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle
                    .extractMessagingStyleFromNotification(copy.getNotification());
            if (style != null && style.getMessages().get(style.getMessages().size() - 1)
                    .getText().toString().contains(text)) {
                return copy.getNotification();
            }
        }
        throw new AssertionError("no copy with: " + text + " in " + carTexts());
    }

    private long timesPressed(String action) {
        return shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> action.equals(intent.getAction())).count();
    }
}
