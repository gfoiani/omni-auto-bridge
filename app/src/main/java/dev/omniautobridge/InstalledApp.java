package dev.omniautobridge;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.XmlResourceParser;
import android.util.Log;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;

/** What the package manager says about another app. */
final class InstalledApp {
    /** Values an app lists in its Android Auto declaration. */
    static final String CAR_NOTIFICATIONS = "notification";
    static final String CAR_MEDIA = "media";

    private static final String TAG = "InstalledApp";
    private static final String CAR_DECLARATION = "com.google.android.gms.car.application";

    private InstalledApp() {
    }

    /** The app's name, or null when it is not visible to this app. */
    static String label(Context context, String packageName) {
        PackageManager manager = context.getPackageManager();
        try {
            return manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0))
                    .toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    static String labelOrPackage(Context context, String packageName) {
        String label = label(context, packageName);
        return label == null ? packageName : label;
    }

    /** Whether the app itself declares this kind of Android Auto support. */
    static boolean supportsCar(Context context, String packageName, String use) {
        PackageManager manager = context.getPackageManager();
        try {
            ApplicationInfo info =
                    manager.getApplicationInfo(packageName, PackageManager.GET_META_DATA);
            int resource = info.metaData == null ? 0 : info.metaData.getInt(CAR_DECLARATION);
            if (resource == 0) {
                return false;
            }
            try (XmlResourceParser xml = manager.getXml(packageName, resource, info)) {
                return xml != null && declares(xml, use);
            }
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (IOException | XmlPullParserException | RuntimeException e) {
            Log.w(TAG, "Unreadable Android Auto declaration in " + packageName, e);
            return false;
        }
    }

    private static boolean declares(XmlResourceParser xml, String use)
            throws IOException, XmlPullParserException {
        for (int event = xml.next(); event != XmlPullParser.END_DOCUMENT; event = xml.next()) {
            if (event == XmlPullParser.START_TAG && "uses".equals(xml.getName())
                    && use.equals(xml.getAttributeValue(null, "name"))) {
                return true;
            }
        }
        return false;
    }
}
