package dev.omniautobridge;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private static final String FILE = "bridge";
    private static final String MIRRORS_ACTIVE = "mirrors_active";

    private static final String UNKNOWN_SOURCES_CONFIRMED = "unknown_sources_confirmed";
    private static final String NOTIFICATIONS_ASKED = "notifications_asked";

    private Prefs() {
    }

    private static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean unknownSourcesConfirmed(Context context) {
        return get(context).getBoolean(UNKNOWN_SOURCES_CONFIRMED, false);
    }

    static void setUnknownSourcesConfirmed(Context context, boolean confirmed) {
        get(context).edit().putBoolean(UNKNOWN_SOURCES_CONFIRMED, confirmed).apply();
    }

    static boolean notificationsAsked(Context context) {
        return get(context).getBoolean(NOTIFICATIONS_ASKED, false);
    }

    static void setNotificationsAsked(Context context) {
        get(context).edit().putBoolean(NOTIFICATIONS_ASKED, true).apply();
    }

    static boolean mirrorsActive(Context context) {
        return get(context).getBoolean(MIRRORS_ACTIVE, false);
    }

    static void setMirrorsActive(Context context, boolean active) {
        get(context).edit().putBoolean(MIRRORS_ACTIVE, active).commit();
    }
}
