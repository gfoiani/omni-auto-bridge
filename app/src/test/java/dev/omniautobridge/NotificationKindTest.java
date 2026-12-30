package dev.omniautobridge;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.app.Notification;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NotificationKindTest {
    private Application app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
    }

    @Test
    public void chatsAreMessages() {
        assertKind(NotificationKind.MESSAGE, TestSupport.chat(app, "Anna", "Ciao"));
        assertKind(NotificationKind.MESSAGE,
                text().setCategory(Notification.CATEGORY_MESSAGE));
        assertKind(NotificationKind.MESSAGE, text().setCategory(Notification.CATEGORY_EMAIL));
        assertKind(NotificationKind.MESSAGE, text().addAction(
                new NotificationCompat.Action.Builder(0, "Reply", TestSupport.broadcast(app, "r"))
                        .addRemoteInput(new androidx.core.app.RemoteInput.Builder("t").build())
                        .build()));
    }

    @Test
    public void otherNotificationsAreAlerts() {
        assertKind(NotificationKind.ALERT, text());
        assertKind(NotificationKind.ALERT, text().setCategory(Notification.CATEGORY_EVENT));
    }

    @Test
    public void whatIsNotAnAlertIsIgnored() {
        assertEquals(NotificationKind.IGNORED, NotificationKind.of(null));
        assertKind(NotificationKind.IGNORED, text().setOngoing(true));
        assertKind(NotificationKind.IGNORED, text().setGroup("g").setGroupSummary(true));
        assertKind(NotificationKind.IGNORED, text().setCategory(Notification.CATEGORY_CALL));
        assertKind(NotificationKind.IGNORED, text().setCategory(Notification.CATEGORY_TRANSPORT));
        assertKind(NotificationKind.IGNORED, text().setProgress(100, 40, false));
        assertKind(NotificationKind.IGNORED, text().setProgress(0, 0, true));
        assertKind(NotificationKind.IGNORED, new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message));
    }

    @Test
    public void whatTheLockScreenHidesIsNotReadToPassengers() {
        assertKind(NotificationKind.IGNORED,
                text().setVisibility(NotificationCompat.VISIBILITY_SECRET));
    }

    private NotificationCompat.Builder text() {
        return new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message)
                .setContentTitle("Citofono").setContentText("Qualcuno alla porta");
    }

    private static void assertKind(NotificationKind expected, NotificationCompat.Builder builder) {
        assertEquals(expected, NotificationKind.of(builder.build()));
    }
}
