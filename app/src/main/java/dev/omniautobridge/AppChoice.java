package dev.omniautobridge;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** One row of the app list. */
record AppChoice(String packageName, String label, Drawable icon, boolean alreadyInCar) {

    /** Reads every app with a launcher icon. Slow: not for the main thread. */
    static List<AppChoice> readAll(Context context) {
        PackageManager manager = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>(Set.of(context.getPackageName()));
        Collator byLanguage = Collator.getInstance();
        return manager.queryIntentActivities(launcher, 0).stream()
                .map(found -> found.activityInfo.applicationInfo)
                .filter(app -> seen.add(app.packageName))
                .map(app -> new AppChoice(app.packageName,
                        manager.getApplicationLabel(app).toString(),
                        manager.getApplicationIcon(app),
                        InstalledApp.supportsCar(context, app.packageName,
                                InstalledApp.CAR_NOTIFICATIONS)))
                .sorted(Comparator
                        .comparing((AppChoice app) -> !AppRules.isOn(context, app.packageName()))
                        .thenComparing(AppChoice::label, byLanguage))
                .collect(Collectors.toList());
    }
}
