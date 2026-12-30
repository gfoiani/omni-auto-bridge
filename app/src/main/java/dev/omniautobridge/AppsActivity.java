package dev.omniautobridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

/** Lets the user choose what each app may send to the car. */
public class AppsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apps);
        new Thread(() -> {
            List<AppChoice> apps = AppChoice.readAll(getApplicationContext());
            runOnUiThread(() -> show(apps));
        }, "read-apps").start();
    }

    private void show(List<AppChoice> apps) {
        if (isDestroyed()) {
            return;
        }
        findViewById(R.id.loading).setVisibility(View.GONE);
        AppsAdapter adapter = new AppsAdapter(apps);
        ListView list = findViewById(R.id.apps);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, position, id) ->
                chooseMode(adapter, apps.get(position)));
    }

    private void chooseMode(AppsAdapter adapter, AppChoice app) {
        AppMode[] modes = AppMode.values();
        String[] labels = new String[modes.length];
        for (AppMode mode : modes) {
            labels[mode.ordinal()] = getString(label(mode));
        }
        new AlertDialog.Builder(this)
                .setTitle(app.label())
                .setSingleChoiceItems(labels, AppRules.mode(this, app.packageName()).ordinal(),
                        (dialog, choice) -> {
                            AppRules.set(this, app.packageName(), modes[choice]);
                            // A car may be connected: show or remove this app's copies now.
                            BridgeListener.refreshIfPossible(this);
                            adapter.notifyDataSetChanged();
                            dialog.dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static int label(AppMode mode) {
        return switch (mode) {
            case OFF -> R.string.mode_off;
            case MESSAGES -> R.string.mode_messages;
            case EVERYTHING -> R.string.mode_everything;
        };
    }

    private final class AppsAdapter extends ArrayAdapter<AppChoice> {
        AppsAdapter(List<AppChoice> apps) {
            super(AppsActivity.this, R.layout.item_app, apps);
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            View row = recycled != null ? recycled
                    : getLayoutInflater().inflate(R.layout.item_app, parent, false);
            AppChoice app = getItem(position);
            AppMode mode = AppRules.mode(getContext(), app.packageName());
            ((ImageView) row.findViewById(R.id.icon)).setImageDrawable(app.icon());
            ((TextView) row.findViewById(R.id.name)).setText(app.label());
            TextView modeText = row.findViewById(R.id.mode);
            modeText.setText(label(mode));
            modeText.setTextColor(getColor(
                    mode == AppMode.OFF ? R.color.text_secondary : R.color.state_done));
            row.findViewById(R.id.note).setVisibility(
                    app.alreadyInCar() ? View.VISIBLE : View.GONE);
            return row;
        }
    }
}
