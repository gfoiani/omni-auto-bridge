package dev.omniautobridge;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.os.Process;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;

import org.robolectric.Robolectric;

import java.util.function.BooleanSupplier;

/** Builders and fakes shared by the tests. */
final class TestSupport {
    static final String TELEGRAM = "org.telegram.messenger";
    private static final long TIMEOUT_MS = 5_000;
    private static final long POLL_MS = 10;

    private TestSupport() {
    }

    /** Stands in for Android Auto's connection provider. */
    public static class FakeCarProvider extends ContentProvider {
        static final int UNAVAILABLE = -2;
        static volatile int state;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args,
                            String order) {
            if (state == UNAVAILABLE) {
                throw new IllegalStateException("provider unavailable");
            }
            MatrixCursor cursor = new MatrixCursor(new String[]{"CarConnectionState"});
            cursor.addRow(new Object[]{state});
            return cursor;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }
    }

    static void androidAutoReports(int state) {
        FakeCarProvider.state = state;
        Robolectric.setupContentProvider(FakeCarProvider.class, "androidx.car.app.connection");
    }

    static void setCarMode(Context context, boolean on) {
        shadowOf(context.getSystemService(UiModeManager.class)).setCurrentModeType(
                on ? Configuration.UI_MODE_TYPE_CAR : Configuration.UI_MODE_TYPE_NORMAL);
    }

    /** Waits for work the app does on its own threads. */
    static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(POLL_MS);
        }
        assertTrue("timed out waiting for: " + what, condition.getAsBoolean());
    }

    static NotificationCompat.Builder chat(Context context, String sender, String... texts) {
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Io").build());
        Person person = new Person.Builder().setName(sender).build();
        long when = 1;
        for (String text : texts) {
            style.addMessage(text, when++, person);
        }
        return new NotificationCompat.Builder(context, "telegram")
                .setSmallIcon(R.drawable.ic_stat_message).setStyle(style);
    }

    static StatusBarNotification posted(Notification notification, int id) {
        return postedBy(TELEGRAM, notification, id);
    }

    static StatusBarNotification postedBy(String packageName, Notification notification, int id) {
        return new StatusBarNotification(packageName, packageName, id, null, Process.myUid(), 0, 0,
                notification, Process.myUserHandle(), 1L);
    }

    /** Makes an app with this name visible to the package manager. */
    static void install(Context context, String packageName, String label) {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = packageName;
        info.applicationInfo.nonLocalizedLabel = label;
        shadowOf(context.getPackageManager()).installPackage(info);
    }

    static PendingIntent broadcast(Context context, String action) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(action).setPackage(context.getPackageName()),
                PendingIntent.FLAG_MUTABLE);
    }

    static boolean wasBroadcast(Application app, String action) {
        return shadowOf(app).getBroadcastIntents().stream()
                .anyMatch(intent -> action.equals(intent.getAction()));
    }
}
