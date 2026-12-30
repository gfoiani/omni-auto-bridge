package dev.omniautobridge;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationManagerCompat;

import java.util.List;

/** Shows at a glance what is in place and what is still missing, with a button for each gap. */
public class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 10;
    private static final String ANDROID_AUTO_SETTINGS =
            SetupCheck.ANDROID_AUTO + ".companion.settings.DefaultSettingsActivity";

    private final CarState.Listener carListener = connected -> runOnUiThread(this::render);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        findViewById(R.id.apps).setOnClickListener(
                v -> open(new Intent(this, AppsActivity.class)));
        findViewById(R.id.test).setOnClickListener(v -> sendTest());
        findViewById(R.id.channel).setOnClickListener(v -> openAlertSettings());
        findViewById(R.id.clear).setOnClickListener(v -> {
            BridgeNotifier.cancelAll(this);
            toast(R.string.copies_cleared);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        CarState.addListener(carListener);
        if (CarState.isConnected(this)) {
            // The user may be back from granting a permission: show what was held back.
            BridgeListener.refreshIfPossible(this);
        } else if (Prefs.mirrorsActive(this)) {
            BridgeNotifier.cancelAll(this);
        }
        render();
    }

    @Override
    protected void onPause() {
        CarState.removeListener(carListener);
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        render();
    }

    private void render() {
        List<SetupCheck> checks = SetupCheck.readAll(this);
        renderSummary(checks);
        ViewGroup container = findViewById(R.id.checks);
        container.removeAllViews();
        for (SetupCheck check : checks) {
            container.addView(createRow(container, check));
        }
    }

    private void renderSummary(List<SetupCheck> checks) {
        int missing = SetupCheck.count(checks, SetupCheck.State.MISSING);
        boolean unverified = SetupCheck.count(checks, SetupCheck.State.UNVERIFIED) > 0;
        TextView title = findViewById(R.id.summary_title);
        ImageView icon = findViewById(R.id.summary_icon);
        if (missing > 0) {
            title.setText(getResources()
                    .getQuantityString(R.plurals.summary_missing, missing, missing));
            icon.setImageResource(R.drawable.ic_state_missing);
        } else if (unverified) {
            title.setText(R.string.summary_verify);
            icon.setImageResource(R.drawable.ic_state_unverified);
        } else if (AppRules.countOn(this) == 0) {
            title.setText(R.string.summary_choose_apps);
            icon.setImageResource(R.drawable.ic_state_unverified);
        } else {
            title.setText(R.string.summary_ready);
            icon.setImageResource(R.drawable.ic_state_done);
        }
        ((TextView) findViewById(R.id.car_status)).setText(carStatus());
        int appsOn = AppRules.countOn(this);
        ((Button) findViewById(R.id.apps)).setText(appsOn == 0 ? getString(R.string.choose_apps)
                : getString(R.string.choose_apps_count, appsOn));
    }

    private int carStatus() {
        if (CarState.isConnected(this)) {
            return R.string.car_connected;
        }
        return CarState.queryRaw(this) == CarState.UNKNOWN
                ? R.string.car_unknown : R.string.car_disconnected;
    }

    private View createRow(ViewGroup parent, SetupCheck check) {
        View row = getLayoutInflater().inflate(R.layout.item_check, parent, false);
        TextView title = row.findViewById(R.id.title);
        TextView detail = row.findViewById(R.id.detail);
        Button action = row.findViewById(R.id.action);
        switch (check.item()) {
            case NOTIFICATIONS -> {
                title.setText(R.string.check_notifications);
                detail.setText(R.string.check_notifications_detail);
                action.setText(R.string.check_notifications_action);
                action.setOnClickListener(v -> allowNotifications());
            }
            case LISTENER -> {
                title.setText(R.string.check_listener);
                detail.setText(R.string.check_listener_detail);
                action.setText(R.string.check_listener_action);
                action.setOnClickListener(v -> openListenerSettings());
            }
            case ANDROID_AUTO_LISTENER -> {
                title.setText(R.string.check_aa_listener);
                detail.setText(R.string.check_aa_listener_detail);
                action.setText(R.string.check_listener_action);
                action.setOnClickListener(v -> openListenerSettings());
            }
            case BATTERY -> {
                title.setText(R.string.check_battery);
                detail.setText(R.string.check_battery_detail);
                action.setText(R.string.check_battery_action);
                action.setOnClickListener(v -> askToKeepRunning());
            }
            case UNKNOWN_SOURCES -> {
                title.setText(R.string.check_unknown_sources);
                detail.setText(R.string.check_unknown_sources_detail);
                action.setText(R.string.check_unknown_sources_action);
                action.setOnClickListener(v -> openAndroidAuto());
            }
        }
        renderState(row, check);
        return row;
    }

    private void renderState(View row, SetupCheck check) {
        boolean done = check.state() == SetupCheck.State.DONE;
        boolean manual = check.item() == SetupCheck.Item.UNKNOWN_SOURCES;
        int icon = switch (check.state()) {
            case DONE -> R.drawable.ic_state_done;
            case MISSING -> R.drawable.ic_state_missing;
            case UNVERIFIED -> R.drawable.ic_state_unverified;
        };
        int color = switch (check.state()) {
            case DONE -> R.color.state_done;
            case MISSING -> R.color.state_missing;
            case UNVERIFIED -> R.color.state_unverified;
        };
        int label = switch (check.state()) {
            case DONE -> manual ? R.string.state_confirmed : R.string.state_done;
            case MISSING -> R.string.state_missing;
            case UNVERIFIED -> R.string.state_unverified;
        };
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        TextView state = row.findViewById(R.id.state);
        state.setText(label);
        state.setTextColor(getColor(color));
        row.findViewById(R.id.detail).setVisibility(done ? View.GONE : View.VISIBLE);
        row.findViewById(R.id.action).setVisibility(done ? View.GONE : View.VISIBLE);
        View confirm = row.findViewById(R.id.confirm);
        confirm.setVisibility(manual && !done ? View.VISIBLE : View.GONE);
        confirm.setOnClickListener(v -> {
            Prefs.setUnknownSourcesConfirmed(this, true);
            render();
        });
    }

    private void allowNotifications() {
        boolean canAsk = Build.VERSION.SDK_INT >= 33
                && !NotificationManagerCompat.from(this).areNotificationsEnabled()
                && (!Prefs.notificationsAsked(this)
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS));
        if (canAsk) {
            Prefs.setNotificationsAsked(this);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        } else if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            openAlertSettings();
        } else {
            open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private void sendTest() {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            allowNotifications();
            return;
        }
        BridgeNotifier.postTest(this);
        toast(R.string.test_sent);
    }

    private void openListenerSettings() {
        open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    private void openAlertSettings() {
        open(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, BridgeNotifier.CHANNEL_MESSAGES));
    }

    private void askToKeepRunning() {
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.fromParts("package", getPackageName(), null));
        try {
            startActivity(request);
        } catch (ActivityNotFoundException | SecurityException e) {
            open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void openAndroidAuto() {
        Intent settings = new Intent().setClassName(SetupCheck.ANDROID_AUTO, ANDROID_AUTO_SETTINGS);
        try {
            startActivity(settings);
        } catch (ActivityNotFoundException | SecurityException e) {
            // Android Auto may rename its settings screen; its system page links to it.
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", SetupCheck.ANDROID_AUTO, null)));
        }
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast(R.string.screen_unavailable);
        }
    }

    private void toast(int text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
