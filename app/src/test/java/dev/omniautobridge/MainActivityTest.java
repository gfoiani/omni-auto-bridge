package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.NotificationManager;
import android.content.Intent;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {
    private Application app;
    private NotificationManager manager;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemService(NotificationManager.class);
        BridgeNotifier.cancelAll(app);
        TestSupport.setCarMode(app, false);
        shadowOf(manager).setNotificationsEnabled(true);
    }

    @Test
    public void theCarStatusLineMatchesWhatAndroidAutoReports() {
        TestSupport.androidAutoReports(2);
        assertEquals(app.getString(R.string.car_connected), carStatus(open()));
        TestSupport.androidAutoReports(0);
        assertEquals(app.getString(R.string.car_disconnected), carStatus(open()));
        TestSupport.androidAutoReports(TestSupport.FakeCarProvider.UNAVAILABLE);
        assertEquals(app.getString(R.string.car_unknown), carStatus(open()));
    }

    @Test
    public void openingTheAppAwayFromTheCarRemovesLeftoverCopies() {
        BridgeNotifier.postMirror(app, "k",
                new Mirror("Anna", false, List.of(new Mirror.Message("Ciao", 1L, "Anna"))), null);
        TestSupport.androidAutoReports(0);

        open();

        assertEquals(0, manager.getActiveNotifications().length);
    }

    @Test
    public void thePermissionIsAskedOnceThenSettingsOpenInstead() {
        shadowOf(manager).setNotificationsEnabled(false);
        MainActivity activity = open();

        allowNotifications(activity);
        assertEquals("android.permission.POST_NOTIFICATIONS",
                shadowOf(activity).getLastRequestedPermission().requestedPermissions[0]);
        shadowOf(activity).clearNextStartedActivities();

        allowNotifications(activity); // Android would silently ignore a second request
        Intent opened = shadowOf(activity).getNextStartedActivity();
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.getAction());
    }

    @Test
    public void aTestMessageIsNotClaimedWhenNotificationsAreOff() {
        shadowOf(manager).setNotificationsEnabled(false);
        MainActivity activity = open();

        activity.findViewById(R.id.test).performClick();

        assertNull(ShadowToast.getTextOfLatestToast());
        assertEquals(0, manager.getActiveNotifications().length);
    }

    @Test
    public void aScreenMissingFromThePhoneIsExplainedInsteadOfCrashing() {
        MainActivity activity = open();
        shadowOf(app).checkActivities(true);

        activity.findViewById(R.id.channel).performClick();

        assertEquals(app.getString(R.string.screen_unavailable),
                ShadowToast.getTextOfLatestToast());
    }

    private static MainActivity open() {
        return Robolectric.buildActivity(MainActivity.class).setup().get();
    }

    private static String carStatus(MainActivity activity) {
        return ((TextView) activity.findViewById(R.id.car_status)).getText().toString();
    }

    private static void allowNotifications(MainActivity activity) {
        ((ViewGroup) activity.findViewById(R.id.checks)).getChildAt(0)
                .findViewById(R.id.action).performClick();
    }
}
