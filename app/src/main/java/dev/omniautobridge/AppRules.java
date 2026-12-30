package dev.omniautobridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Set;

/** Remembers which apps the user chose. An app that was never chosen is off. */
final class AppRules {
    private static final String TAG = "AppRules";
    private static final String FILE = "apps";

    private AppRules() {
    }

    static AppMode mode(Context context, String packageName) {
        if (packageName == null) {
            return AppMode.OFF;
        }
        String name = prefs(context).getString(packageName, null);
        if (name == null) {
            return AppMode.OFF;
        }
        try {
            return AppMode.valueOf(name);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Unknown mode saved for an app: treated as off", e);
            return AppMode.OFF;
        }
    }

    static boolean isOn(Context context, String packageName) {
        return mode(context, packageName) != AppMode.OFF;
    }

    static void set(Context context, String packageName, AppMode mode) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (mode == AppMode.OFF) {
            editor.remove(packageName);
        } else {
            editor.putString(packageName, mode.name());
        }
        editor.apply();
    }

    static Set<String> chosen(Context context) {
        return Set.copyOf(prefs(context).getAll().keySet());
    }

    static int countOn(Context context) {
        return prefs(context).getAll().size();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
