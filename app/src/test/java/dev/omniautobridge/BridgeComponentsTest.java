package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BridgeComponentsTest {
    private static final Mirror MIRROR =
            new Mirror("Anna", false, List.of(new Mirror.Message("Ciao", 1L, "Anna")));

    private Application app;
    private NotificationManager manager;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        BridgeNotifier.cancelAll(app);
    }

    @Test
    public void appCannotAccessTheInternet() throws Exception {
        PackageInfo info = app.getPackageManager()
                .getPackageInfo(app.getPackageName(), PackageManager.GET_PERMISSIONS);

        assertFalse(Arrays.asList(info.requestedPermissions)
                .contains("android.permission.INTERNET"));
    }

    @Test
    public void appDeclaresAndroidAutoNotificationSupport() throws Exception {
        Bundle metaData = app.getPackageManager().getApplicationInfo(
                app.getPackageName(), PackageManager.GET_META_DATA).metaData;

        assertTrue(metaData.containsKey("com.google.android.gms.car.application"));
    }

    @Test
    public void orphanCopiesAreRemovedAndCurrentOnesStay() {
        BridgeNotifier.postMirror(app, "current", MIRROR, null);
        BridgeNotifier.postMirror(app, "orphan", MIRROR, null);

        BridgeNotifier.cancelOrphans(app, Set.of("current"));

        assertEquals(1, manager.getActiveNotifications().length);
        assertEquals("current", manager.getActiveNotifications()[0].getTag());
    }

    @Test
    public void readingInTheCarMarksTheChatAsReadInTelegram() {
        BridgeStore.put("k", target(null, broadcast("tg.READ"), null));
        BridgeNotifier.postMirror(app, "k", MIRROR, null);

        new MarkReadReceiver().onReceive(app, withKey("k"));

        assertTrue(wasBroadcast("tg.READ"));
        assertEquals(0, manager.getActiveNotifications().length);
    }

    @Test
    public void dismissingInTheCarIsRelayedOnlyWhileConnected() {
        BridgeStore.put("k", target(null, null, broadcast("tg.DELETE")));

        new DismissReceiver().onReceive(app, withKey("k"));
        assertFalse(wasBroadcast("tg.DELETE"));

        setCarMode(true);
        new DismissReceiver().onReceive(app, withKey("k"));
        assertTrue(wasBroadcast("tg.DELETE"));
    }

    @Test
    public void replyWithoutAKnownChatIsReportedAndNotSent() {
        reply("unknown", "Ciao");

        assertEquals("Reply not sent", statusTitle());
    }

    @Test
    public void replyIsReportedWhenTelegramOffersNoReplyAction() {
        BridgeStore.put("k", target(null, null, null));

        reply("k", "Ciao");

        assertEquals("Reply not available", statusTitle());
    }

    @Test
    public void testNotificationReplyIsConfirmedOnThePhone() {
        BridgeNotifier.postTest(app);

        reply(manager.getActiveNotifications()[0].getTag(), "Prova");

        assertEquals("Test reply received", statusTitle());
    }

    @Test
    public void carModeIsUsedWhenAndroidAutoStateIsUnavailable() {
        assertFalse(CarState.isConnected(app));
        setCarMode(true);
        assertTrue(CarState.isConnected(app));
    }

    @Test
    public void settingsScreenOpens() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        assertFalse(activity.isFinishing());
    }

    @Test
    public void disconnectingForgetsEveryReplyTarget() {
        BridgeStore.put("k", target(null, null, null));

        BridgeNotifier.cancelAll(app);

        assertNull(BridgeStore.get("k"));
    }

    private static BridgeStore.Target target(PendingIntent reply, PendingIntent read,
                                             PendingIntent delete) {
        return new BridgeStore.Target(reply, null, read, delete, "k", "Anna", false);
    }

    private PendingIntent broadcast(String action) {
        return PendingIntent.getBroadcast(app, 0,
                new Intent(action).setPackage(app.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
    }

    private boolean wasBroadcast(String action) {
        return shadowOf(app).getBroadcastIntents().stream()
                .anyMatch(intent -> action.equals(intent.getAction()));
    }

    private static Intent withKey(String key) {
        return new Intent().putExtra(BridgeNotifier.EXTRA_KEY, key);
    }

    private void reply(String key, String text) {
        Intent intent = withKey(key);
        Bundle results = new Bundle();
        results.putCharSequence(BridgeNotifier.KEY_REPLY, text);
        androidx.core.app.RemoteInput.addResultsToIntent(new androidx.core.app.RemoteInput[]{
                new androidx.core.app.RemoteInput.Builder(BridgeNotifier.KEY_REPLY).build()
        }, intent, results);
        new ReplyReceiver().onReceive(app, intent);
    }

    private String statusTitle() {
        for (Notification notification : shadowOf(manager).getAllNotifications()) {
            if (BridgeNotifier.CHANNEL_STATUS.equals(notification.getChannelId())) {
                return notification.extras.getString(Notification.EXTRA_TITLE);
            }
        }
        return null;
    }

    private void setCarMode(boolean on) {
        shadowOf(app.getSystemService(UiModeManager.class)).setCurrentModeType(
                on ? Configuration.UI_MODE_TYPE_CAR : Configuration.UI_MODE_TYPE_NORMAL);
    }
}
