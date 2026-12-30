package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppsActivityTest {
    private Application app;

    @Before
    public void setUp() throws Exception {
        app = ApplicationProvider.getApplicationContext();
        launchable("com.example.chat", "Chat");
        launchable("com.example.door", "Citofono");
    }

    @Test
    public void chosenAppsComeFirstAndThisAppIsNotListed() {
        AppRules.set(app, "com.example.door", AppMode.EVERYTHING);

        List<String> labels = AppChoice.readAll(app).stream().map(AppChoice::label).toList();

        assertEquals(List.of("Citofono", "Chat"), labels);
    }

    @Test
    public void choosingAModeIsRememberedAndShown() throws Exception {
        AppsActivity activity = Robolectric.buildActivity(AppsActivity.class).setup().get();
        ListView list = activity.findViewById(R.id.apps);
        TestSupport.await("apps listed", () -> list.getAdapter() != null);

        shadowOf(list).performItemClick(0);
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        shadowOf(dialog.getListView()).performItemClick(AppMode.EVERYTHING.ordinal());
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(AppMode.EVERYTHING, AppRules.mode(app, "com.example.chat"));
        assertEquals(app.getString(R.string.mode_everything), ((TextView) list.getAdapter()
                .getView(0, null, list).findViewById(R.id.mode)).getText().toString());
    }

    @Test
    public void appsAreOffUntilChosenAndCanBeTurnedOffAgain() {
        assertEquals(AppMode.OFF, AppRules.mode(app, "com.example.chat"));
        AppRules.set(app, "com.example.chat", AppMode.MESSAGES);
        assertEquals(1, AppRules.countOn(app));
        AppRules.set(app, "com.example.chat", AppMode.OFF);
        assertEquals(0, AppRules.countOn(app));
    }

    @Test
    public void anUnreadableSavedModeMeansOff() {
        app.getSharedPreferences("apps", 0).edit().putString("x", "FUTURE").commit();

        assertEquals(AppMode.OFF, AppRules.mode(app, "x"));
    }

    @Test
    public void androidAutoSupportIsReadFromTheOtherAppsDeclaration() {
        String self = app.getPackageName(); // declares both kinds
        assertTrue(InstalledApp.supportsCar(app, self, InstalledApp.CAR_NOTIFICATIONS));
        assertTrue(InstalledApp.supportsCar(app, self, InstalledApp.CAR_MEDIA));
        assertFalse(InstalledApp.supportsCar(app, self, "template"));
        assertFalse(InstalledApp.supportsCar(app, "com.example.chat", InstalledApp.CAR_MEDIA));
        assertFalse(InstalledApp.supportsCar(app, "not.installed", InstalledApp.CAR_MEDIA));
    }

    private void launchable(String packageName, String label) throws Exception {
        TestSupport.install(app, packageName, label);
        ComponentName main = new ComponentName(packageName, packageName + ".Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(main);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(main, filter);
    }
}
