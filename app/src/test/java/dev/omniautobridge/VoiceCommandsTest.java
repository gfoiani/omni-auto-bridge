package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

/** Which notification buttons can be pressed by voice, and what the driver has to say. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VoiceCommandsTest {
    private Application app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
    }

    @Test
    public void aButtonIsFoundWhateverTheCaseAccentsAndPunctuation() {
        assertEquals("Sì, apri!", match("si apri", "Sì, apri!", "Ignora"));
        assertEquals("Ignora", match(" IGNORA. ", "Sì, apri!", "Ignora"));
    }

    @Test
    public void theBeginningOfALabelIsEnough() {
        assertEquals("Apri cancello", match("apri", "Apri cancello", "Ignora"));
    }

    @Test
    public void anExactLabelWinsOverALongerOne() {
        assertEquals("Apri", match("apri", "Apri", "Apri tutto"));
    }

    @Test
    public void anAmbiguousAnswerPressesNothing() {
        assertNull(match("apri", "Apri cancello", "Apri garage"));
        assertNull(match("apri", "Apri", "Apri"));
    }

    @Test
    public void aSentenceThatOnlyContainsALabelPressesNothing() {
        assertNull(match("non apri", "Apri", "Ignora"));
        assertNull(match("apri domani", "Apri", "Ignora"));
        assertNull(match("ap", "Apri", "Ignora"));
        assertNull(match("", "Apri"));
        assertNull(match("...", "Apri"));
    }

    @Test
    public void labelsInOtherAlphabetsWork() {
        assertEquals("Открыть", match("открыть", "Открыть", "Закрыть"));
    }

    @Test
    public void buttonsThatNeedAnUnlockedPhoneAreNeverOffered() {
        Notification notification = notification(
                new NotificationCompat.Action.Builder(0, "Disarma", broadcast("a"))
                        .setAuthenticationRequired(true).build(),
                action("Ignora"));

        assertEquals(List.of("Ignora"), labels(notification));
    }

    @Test
    public void buttonsThatOpenAScreenOrAskForTextAreNotOffered() {
        PendingIntent screen = PendingIntent.getActivity(app, 0,
                new Intent(app, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = notification(
                new NotificationCompat.Action.Builder(0, "Dettagli", screen).build(),
                new NotificationCompat.Action.Builder(0, "Rispondi", broadcast("b"))
                        .addRemoteInput(new androidx.core.app.RemoteInput.Builder("t").build())
                        .build(),
                new NotificationCompat.Action.Builder(0, "🔔", broadcast("c")).build(),
                action("Posticipa"));

        assertEquals(List.of("Posticipa"), labels(notification));
    }

    @Test
    @Config(sdk = 30)
    public void beforeAndroid12NoButtonIsOfferedBecauseLocksCannotBeRecognized() {
        assertEquals(List.of(), labels(notification(action("Apri"))));
    }

    @Test
    public void aNotificationWithoutButtonsOffersNothing() {
        assertTrue(VoiceCommand.readAll(notification()).isEmpty());
    }

    private String match(String spoken, String... labels) {
        List<VoiceCommand> commands = Arrays.stream(labels)
                .map(label -> new VoiceCommand(label, broadcast(label))).toList();
        VoiceCommand found = VoiceCommand.match(commands, spoken);
        return found == null ? null : found.label();
    }

    private static List<String> labels(Notification notification) {
        return VoiceCommand.readAll(notification).stream().map(VoiceCommand::label).toList();
    }

    private NotificationCompat.Action action(String label) {
        return new NotificationCompat.Action.Builder(0, label, broadcast(label)).build();
    }

    private Notification notification(NotificationCompat.Action... actions) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message);
        for (NotificationCompat.Action action : actions) {
            builder.addAction(action);
        }
        return builder.build();
    }

    private PendingIntent broadcast(String action) {
        return TestSupport.broadcast(app, action);
    }
}
