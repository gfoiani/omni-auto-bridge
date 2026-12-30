package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.app.NotificationManager;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

/** Reading Android Auto's state, and what the two background receivers do with it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CarStateTest {
    private static final int DISCONNECTED = 0;
    private static final int NATIVE = 1;
    private static final int PROJECTION = 2;
    private static final Mirror MIRROR =
            new Mirror("Anna", false, List.of(new Mirror.Message("Ciao", 1L, "Anna")));

    private Application app;
    private NotificationManager manager;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        AppRules.set(app, TestSupport.TELEGRAM, AppMode.MESSAGES);
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, false);
    }

    @Test
    public void bothKindsOfCarConnectionCountAsConnected() {
        TestSupport.androidAutoReports(NATIVE);
        assertTrue(CarState.isConnected(app));
        TestSupport.androidAutoReports(PROJECTION);
        assertTrue(CarState.isConnected(app));
    }

    @Test
    public void androidAutosAnswerWinsOverTheSystemCarMode() {
        TestSupport.setCarMode(app, true);
        TestSupport.androidAutoReports(DISCONNECTED);

        assertFalse(CarState.isConnected(app));
    }

    @Test
    public void aFailingProviderIsReportedAsUnknown() {
        TestSupport.androidAutoReports(TestSupport.FakeCarProvider.UNAVAILABLE);

        assertEquals(CarState.UNKNOWN, CarState.queryRaw(app));
        assertFalse(CarState.isConnected(app));
    }

    @Test
    public void disconnectingRemovesEveryCopy() throws Exception {
        BridgeNotifier.postMirror(app, "k", MIRROR, null);
        TestSupport.androidAutoReports(DISCONNECTED);

        app.sendBroadcast(new Intent(app, CarConnectionReceiver.class));

        TestSupport.await("copies removed", () -> manager.getActiveNotifications().length == 0);
        assertFalse(Prefs.mirrorsActive(app));
    }

    @Test
    public void connectingCopiesMessagesThatWereAlreadyWaiting() throws Exception {
        TestSupport.androidAutoReports(DISCONNECTED);
        var controller = Robolectric.buildService(BridgeListener.class).create();
        shadowOf(controller.get()).addActiveNotification(
                TestSupport.posted(TestSupport.chat(app, "Anna", "Ciao").build(), 7));
        TestSupport.androidAutoReports(PROJECTION);

        app.sendBroadcast(new Intent(app, CarConnectionReceiver.class));

        try {
            TestSupport.await("waiting message copied",
                    () -> manager.getActiveNotifications().length == 1);
        } finally {
            controller.destroy();
        }
    }

    @Test
    public void periodicCleanupRemovesCopiesLeftAfterAMissedDisconnect() throws Exception {
        BridgeNotifier.postMirror(app, "k", MIRROR, null);
        TestSupport.androidAutoReports(DISCONNECTED);

        app.sendBroadcast(new Intent(app, CleanupReceiver.class));

        TestSupport.await("copies removed", () -> manager.getActiveNotifications().length == 0);
    }

    @Test
    public void periodicCleanupKeepsCopiesWhileDriving() throws Exception {
        BridgeNotifier.postMirror(app, "k", MIRROR, null);
        TestSupport.androidAutoReports(PROJECTION);
        BridgeNotifier.cancelCleanup(app);
        var alarms = shadowOf(
                app.getSystemService(AlarmManager.class));
        assertEquals(0, alarms.getScheduledAlarms().size());

        app.sendBroadcast(new Intent(app, CleanupReceiver.class));

        TestSupport.await("next cleanup scheduled",
                () -> alarms.getScheduledAlarms().size() == 1);
        assertEquals(1, manager.getActiveNotifications().length);
    }

    @Test
    public void listenersHearAboutConnectionChanges() throws Exception {
        boolean[] heard = new boolean[1];
        CarState.Listener listener = connected -> heard[0] = connected;
        TestSupport.androidAutoReports(PROJECTION);
        // Robolectric keeps static fields between tests but replaces the Application, so the
        // receiver registered by an earlier test is gone.
        ReflectionHelpers.setStaticField(CarState.class, "started", false);
        CarState.start(app);
        CarState.addListener(listener);

        app.sendBroadcast(
                new Intent("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"));

        try {
            TestSupport.await("listener told", () -> heard[0]);
        } finally {
            CarState.removeListener(listener);
        }
    }
}
