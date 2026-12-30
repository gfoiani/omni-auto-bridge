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
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.media.browse.MediaBrowser;
import android.media.session.PlaybackState;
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

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** The driver writes first, by picking a chat that has already written. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class WriteToTest {
    private static final String WRITE = "write";
    private static final String SLACK = "com.Slack";

    /** Keeps what the screen tells every connected app. */
    public static class ObservedScreen extends MediaBridgeService {
        PlaybackState published;

        @Override
        public void stateChanged(PlaybackState state) {
            published = state;
            super.stateChanged(state);
        }
    }

    private Application app;
    private ServiceController<BridgeListener> controller;
    private ServiceController<ObservedScreen> screenController;
    private ObservedScreen screen;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        ChatBook.clear();
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, false);
        TestSupport.install(app, TestSupport.TELEGRAM, "Telegram");
        AppRules.set(app, TestSupport.TELEGRAM, AppMode.MESSAGES);
        controller = Robolectric.buildService(BridgeListener.class).create();
        screenController = Robolectric.buildService(ObservedScreen.class).create();
        screen = screenController.get();
    }

    @After
    public void tearDown() throws Exception {
        screenController.destroy();
        controller.destroy();
        assertTrue(controller.get().worker.awaitTermination(5, TimeUnit.SECONDS));
    }

    @Test
    public void whoWroteBeforeTheDriveCanBeWrittenTo() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));
        receive(chat("Marco", "m", 2, "to.marco"));

        assertEquals(List.of("Marco (Telegram)", "Anna (Telegram)"), listed());
    }

    @Test
    public void theAnswerGoesToTheChosenChat() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));
        receive(chat("Marco", "m", 2, "to.marco"));
        TestSupport.setCarMode(app, true);

        screen.choose(idOf("Anna (Telegram)"));
        Notification prompt = onlyCarMessage();
        assertEquals("Message for Anna (Telegram)", NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(prompt).getMessages().get(0)
                .getPerson().getName().toString());
        answer(prompt, "Arrivo tra dieci minuti");

        assertEquals("Arrivo tra dieci minuti", sentTo("to.anna"));
        assertNull(sentTo("to.marco"));
        assertEquals(0, carMessages().size());
    }

    @Test
    public void aRequestNamingOneChatAsksWhatToWriteAndSendsNothing() throws Exception {
        receive(chat("Anna Rossi", "a", 1, "to.anna"));

        assertTrue(screen.writeToSomeoneNamedIn("messaggio per Anna Rossi"));
        assertEquals(1, carMessages().size());
        assertTrue("first words are enough alone", screen.writeToSomeoneNamedIn("anna"));

        assertNull(sentTo("to.anna"));
        assertFalse(screen.writeToSomeoneNamedIn("la musica di Anna"));
        assertFalse(screen.writeToSomeoneNamedIn(""));
        assertFalse(screen.writeToSomeoneNamedIn(null));
    }

    @Test
    public void aNameThatFitsTwoChatsChoosesNeither() throws Exception {
        receive(chat("Anna Rossi", "a", 1, "to.anna"));
        receive(chat("Anna Verdi", "b", 2, "to.other"));

        assertFalse(screen.writeToSomeoneNamedIn("Anna"));
        assertTrue(screen.writeToSomeoneNamedIn("Anna Verdi"));
    }

    @Test
    public void namingTheAppTellsApartTheSamePersonInTwoApps() throws Exception {
        TestSupport.install(app, SLACK, "Slack");
        AppRules.set(app, SLACK, AppMode.MESSAGES);
        receive(chat("Anna", "a", 1, "tg.anna"));
        receive(TestSupport.postedBy(SLACK, builder("Anna", "a", "slack.anna").build(), 1));

        assertNull("which one?", ChatBook.find(app, "Anna"));
        for (String request : List.of("Telegram Anna", "Anna su Telegram", "Anna (Telegram)",
                "scrivi con Telegram a Anna", "messaggio Telegram per Anna")) {
            assertEquals(request, "Anna (Telegram)", ChatBook.find(app, request).name());
        }
        assertEquals("Anna (Slack)", ChatBook.find(app, "scrivi con slack ad anna").name());
    }

    @Test
    public void anotherAppIsNeverUsedInsteadOfTheOneNamed() throws Exception {
        TestSupport.install(app, SLACK, "Slack");
        AppRules.set(app, SLACK, AppMode.MESSAGES);
        receive(chat("Anna", "a", 1, "tg.anna"));

        assertNull(ChatBook.find(app, "scrivi con Slack a Anna"));
        assertTrue("explained, no audio starts", screen.writeToSomeoneNamedIn("Slack Anna"));
        assertEquals(0, carMessages().size());
    }

    @Test
    public void theLongestNameSaidWins() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));
        receive(chat("Anna Rossi", "b", 2, "to.rossi"));

        assertEquals("Anna Rossi (Telegram)", ChatBook.find(app, "Anna Rossi su Telegram").name());
        assertEquals("Anna (Telegram)", ChatBook.find(app, "Telegram Anna").name());
    }

    /** The list of chats is an extra: messages matter more. */
    @Test
    public void aProblemWithTheListDoesNotStopMessages() throws Exception {
        TestSupport.setCarMode(app, true);
        ChatBook.setListener(() -> {
            throw new IllegalStateException("screen gone");
        });

        receive(chat("Anna", "a", 1, "to.anna"));

        assertEquals(1, app.getSystemService(NotificationManager.class)
                .getActiveNotifications().length);
    }

    @Test
    public void twoChatsThatLookTheSameAreNotOffered() throws Exception {
        receive(chat("Marco", "m1", 1, "to.marco1"));
        String first = idOf("Marco (Telegram)");
        receive(chat("Marco", "m2", 2, "to.marco2"));

        assertEquals(List.of(app.getString(R.string.write_empty)), listed());
        screen.choose(first);
        assertEquals(0, carMessages().size());
    }

    @Test
    public void anActionTheAppReusedForAnotherChatIsNeverUsedForTheFirst() throws Exception {
        receive(chat("Anna", "a", 1, "to.last"));
        TestSupport.setCarMode(app, true);
        screen.choose(idOf("Anna (Telegram)"));
        Notification prompt = onlyCarMessage();

        receive(chat("Capo", "c", 1, "to.last"));
        answer(prompt, "Ti amo");

        assertNull(sentTo("to.last"));
        assertEquals(List.of("Capo (Telegram)"), listed());
    }

    @Test
    public void anAppTurnedOffMeanwhileSendsNothing() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));
        screen.choose(idOf("Anna (Telegram)"));
        Notification prompt = onlyCarMessage();

        AppRules.set(app, TestSupport.TELEGRAM, AppMode.OFF);
        answer(prompt, "Ciao");

        assertNull(sentTo("to.anna"));
    }

    @Test
    public void aGroupWithoutANameIsNotOfferedAsOneOfItsMembers() throws Exception {
        NotificationCompat.Builder group = builder("Anna", "g", "to.group");
        NotificationCompat.MessagingStyle style = style("Anna", "anna");
        style.setGroupConversation(true);
        receive(TestSupport.posted(group.setStyle(style).setShortcutId("g").build(), 1));

        assertEquals(List.of(app.getString(R.string.write_empty)), listed());
    }

    @Test
    public void chatsKnownOnlyByTitleAreNotOffered() throws Exception {
        receive(TestSupport.posted(builder("Anna", null, "to.anna").build(), 1));

        assertEquals(List.of(app.getString(R.string.write_empty)), listed());
    }

    /** The playback state is shared with whoever is connected, not only with the car. */
    @Test
    public void theSharedStateNeverNamesTheChat() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));

        screen.choose(idOf("Anna (Telegram)"));

        String shown = screen.published.getErrorMessage().toString();
        assertEquals(app.getString(R.string.write_open), shown);
        assertFalse(shown, shown.contains("Anna"));
    }

    @Test
    public void theCarScreenStartsWithFolders() {
        List<MediaBrowser.MediaItem> root = screen.children("root");

        assertEquals(2, root.size());
        assertTrue(root.stream().allMatch(item -> item.isBrowsable() && !item.isPlayable()));
    }

    @Test
    public void onlyTheRealAndroidAutoSeesTheChats() {
        shadowOf(app.getPackageManager()).setPackagesForUid(10, SetupCheck.ANDROID_AUTO);
        shadowOf(app.getPackageManager()).setPackagesForUid(11, "com.example.spy");
        shadowOf(app.getPackageManager()).setPackagesForUid(12, "com.google.android.apps.bard");

        assertEquals("root", screen.onGetRoot(SetupCheck.ANDROID_AUTO, 10, null).getRootId());
        assertNull(screen.onGetRoot(SetupCheck.ANDROID_AUTO, 11, null));
        assertNull(screen.onGetRoot("com.example.spy", 11, new Bundle()));
        assertNotNull(screen.onGetRoot("com.google.android.apps.bard", 12, null));
    }

    /** Whoever is connected can ask for any folder by name, not only for those it was shown. */
    @Test
    public void anAssistantThatAsksForTheChatsGetsNothing() throws Exception {
        receive(chat("Anna", "a", 1, "to.anna"));

        assertEquals(1, screen.childrenFor(SetupCheck.ANDROID_AUTO, WRITE).size());
        for (String folder : List.of("root", WRITE, "audio", "nothing")) {
            assertEquals(folder, List.of(),
                    screen.childrenFor("com.google.android.apps.bard", folder));
        }
    }

    private void receive(StatusBarNotification sbn) throws Exception {
        controller.get().onNotificationPosted(sbn);
        controller.get().worker.submit(() -> { }).get(5, TimeUnit.SECONDS);
    }

    private StatusBarNotification chat(String name, String personKey, int id, String action) {
        return TestSupport.posted(builder(name, personKey, action).build(), id);
    }

    private NotificationCompat.Builder builder(String name, String personKey, String action) {
        PendingIntent reply = TestSupport.broadcast(app, action);
        return new NotificationCompat.Builder(app, "telegram")
                .setSmallIcon(R.drawable.ic_stat_message)
                .setStyle(style(name, personKey))
                .addAction(new NotificationCompat.Action.Builder(0, "Rispondi", reply)
                        .addRemoteInput(new androidx.core.app.RemoteInput.Builder("text").build())
                        .build());
    }

    private static NotificationCompat.MessagingStyle style(String name, String personKey) {
        return new NotificationCompat.MessagingStyle(new Person.Builder().setName("Io").build())
                .addMessage("Ciao", 1L,
                        new Person.Builder().setName(name).setKey(personKey).build());
    }

    private List<String> listed() {
        return screen.children(WRITE).stream()
                .map(item -> item.getDescription().getTitle().toString())
                .collect(Collectors.toList());
    }

    private String idOf(String name) {
        return screen.children(WRITE).stream()
                .filter(item -> name.contentEquals(item.getDescription().getTitle()))
                .findFirst().orElseThrow().getMediaId();
    }

    /** The requests for a text shown in the car. */
    private List<Notification> carMessages() {
        return List.of(app.getSystemService(NotificationManager.class).getActiveNotifications())
                .stream().filter(copy -> WriteTo.isPrompt(copy.getTag()) && copy.getId() == 1)
                .map(StatusBarNotification::getNotification).collect(Collectors.toList());
    }

    private Notification onlyCarMessage() {
        assertEquals(1, carMessages().size());
        return carMessages().get(0);
    }

    /** What Android Auto does with the driver's words. */
    private void answer(Notification prompt, String text) {
        NotificationCompat.Action reply = NotificationCompat.getInvisibleActions(prompt).stream()
                .filter(action -> action.getSemanticAction()
                        == NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .findFirst().orElseThrow();
        assertNotNull(reply.getRemoteInputs());
        Intent intent = new Intent(shadowOf(reply.actionIntent).getSavedIntent());
        Bundle words = new Bundle();
        words.putCharSequence(BridgeNotifier.KEY_REPLY, text);
        RemoteInput.addResultsToIntent(
                new RemoteInput[]{new RemoteInput.Builder(BridgeNotifier.KEY_REPLY).build()},
                intent, words);
        new ReplyReceiver().onReceive(app, intent);
    }

    /** The text the app was asked to send through this action, or null. */
    private String sentTo(String action) {
        return shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> action.equals(intent.getAction())).findFirst()
                .map(intent -> RemoteInput.getResultsFromIntent(intent).getCharSequence("text")
                        .toString()).orElse(null);
    }
}
