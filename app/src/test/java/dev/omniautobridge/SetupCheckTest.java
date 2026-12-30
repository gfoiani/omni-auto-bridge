package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SetupCheckTest {
    private static final int LISTENER_ROW = 1;
    private static final int BATTERY_ROW = 3;
    private static final int UNKNOWN_SOURCES_ROW = 4;

    private Application app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        BridgeNotifier.ensureChannels(app); // the "messages" channel must exist to read its importance
        // Settings persist between tests; start each with no listener granted.
        Settings.Secure.putString(app.getContentResolver(), "enabled_notification_listeners", "");
        shadowOf(app.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
    }

    @Test
    public void missingPermissionsAreReportedAsMissing() {
        shadowOf(app.getSystemService(NotificationManager.class)).setNotificationsEnabled(false);

        assertEquals(SetupCheck.State.MISSING, state(SetupCheck.Item.NOTIFICATIONS));
        assertEquals(SetupCheck.State.MISSING, state(SetupCheck.Item.LISTENER));
        assertEquals(SetupCheck.State.MISSING, state(SetupCheck.Item.ANDROID_AUTO_LISTENER));
        assertEquals(SetupCheck.State.MISSING, state(SetupCheck.Item.BATTERY));
    }

    @Test
    public void grantedPermissionsAreReportedAsDone() {
        grantEverythingReadable();

        assertEquals(4, SetupCheck.count(SetupCheck.readAll(app), SetupCheck.State.DONE));
    }

    /** Then messages reach the car's notification list, but no banner appears to answer from. */
    @Test
    public void popUpsTurnedOffAreReportedAsMissing() {
        app.getSystemService(NotificationManager.class).getNotificationChannel(
                BridgeNotifier.CHANNEL_MESSAGES).setImportance(NotificationManager.IMPORTANCE_DEFAULT);

        assertEquals(SetupCheck.State.MISSING, state(SetupCheck.Item.NOTIFICATIONS));
    }

    @Test
    public void unknownSourcesIsNeverClaimedUntilTheUserConfirmsIt() {
        assertEquals(SetupCheck.State.UNVERIFIED, state(SetupCheck.Item.UNKNOWN_SOURCES));
        Prefs.setUnknownSourcesConfirmed(app, true);
        assertEquals(SetupCheck.State.DONE, state(SetupCheck.Item.UNKNOWN_SOURCES));
    }

    @Test
    public void screenOffersAnActionOnlyForWhatIsMissing() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertEquals(View.VISIBLE, action(activity, LISTENER_ROW).getVisibility());

        action(activity, LISTENER_ROW).performClick();
        Intent opened = shadowOf(activity).getNextStartedActivity();
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, opened.getAction());

        grantEverythingReadable();
        MainActivity ready = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertEquals(View.GONE, action(ready, LISTENER_ROW).getVisibility());
        assertEquals(app.getString(R.string.summary_verify), summary(ready));
    }

    @Test
    public void readyIsNotClaimedUntilAnAppIsChosen() {
        grantEverythingReadable();
        Prefs.setUnknownSourcesConfirmed(app, true);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        assertEquals(app.getString(R.string.summary_choose_apps), summary(activity));
        activity.findViewById(R.id.apps).performClick();
        assertEquals(AppsActivity.class.getName(), shadowOf(activity).getNextStartedActivity()
                .getComponent().getClassName());
    }

    @Test
    public void confirmingTheLastStepShowsThatEverythingIsReady() {
        grantEverythingReadable();
        AppRules.set(app, TestSupport.TELEGRAM, AppMode.MESSAGES);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        row(activity, UNKNOWN_SOURCES_ROW).findViewById(R.id.confirm).performClick();

        assertEquals(app.getString(R.string.summary_ready), summary(activity));
    }

    @Test
    public void everyActionButtonOpensSomething() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        for (int row = LISTENER_ROW; row <= UNKNOWN_SOURCES_ROW; row++) {
            action(activity, row).performClick();
            assertNotNull("row " + row, shadowOf(activity).getNextStartedActivity());
        }
        activity.findViewById(R.id.channel).performClick();
        assertNotNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void theBatteryButtonAsksDirectlyInsteadOfOpeningAListWithoutThisApp()
            throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        action(activity, BATTERY_ROW).performClick();

        Intent opened = shadowOf(activity).getNextStartedActivity();
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, opened.getAction());
        assertEquals("package:" + app.getPackageName(), opened.getDataString());
        // Android closes the request at once when the permission is not declared.
        assertTrue(Arrays.asList(app.getPackageManager().getPackageInfo(app.getPackageName(),
                        PackageManager.GET_PERMISSIONS).requestedPermissions)
                .contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
    }

    @Test
    public void theBatteryListOpensOnPhonesWithoutTheDirectRequest() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        ComponentName list = new ComponentName("com.android.settings", "BatteryList");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(list);
        IntentFilter filter =
                new IntentFilter(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(list, filter);
        shadowOf(app).checkActivities(true);

        action(activity, BATTERY_ROW).performClick();

        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test
    public void testButtonPostsAMessageAndClearRemovesIt() {
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        activity.findViewById(R.id.test).performClick();
        assertEquals(1, manager.getActiveNotifications().length);
        activity.findViewById(R.id.clear).performClick();
        assertEquals(0, manager.getActiveNotifications().length);
    }

    @Test
    public void manifestLetsTheAppReadAndroidAutoConnectionState() throws Exception {
        String manifest = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get("src/main/AndroidManifest.xml")));

        assertTrue(manifest.substring(manifest.indexOf("<queries>"), manifest.indexOf("</queries>"))
                .contains("androidx.car.app.connection"));
    }

    private void grantEverythingReadable() {
        Settings.Secure.putString(app.getContentResolver(), "enabled_notification_listeners",
                app.getPackageName() + "/a.B:" + SetupCheck.ANDROID_AUTO + "/a.B");
        shadowOf(app.getSystemService(PowerManager.class))
                .setIgnoringBatteryOptimizations(app.getPackageName(), true);
    }

    private SetupCheck.State state(SetupCheck.Item item) {
        return SetupCheck.readAll(app).stream().filter(check -> check.item() == item)
                .findFirst().orElseThrow().state();
    }

    private static View row(MainActivity activity, int index) {
        return ((ViewGroup) activity.findViewById(R.id.checks)).getChildAt(index);
    }

    private static View action(MainActivity activity, int index) {
        return row(activity, index).findViewById(R.id.action);
    }

    private static String summary(MainActivity activity) {
        return ((TextView) activity.findViewById(R.id.summary_title)).getText().toString();
    }
}
