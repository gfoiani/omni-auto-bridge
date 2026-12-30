package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.res.Configuration;
import android.os.Process;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BridgeListenerTest {

    private Application app;
    private ServiceController<BridgeListener> controller;
    private BridgeListener listener;

    @Before
    public void setUp() throws Exception {
        app = ApplicationProvider.getApplicationContext();
        BridgeNotifier.cancelAll(app);
        shadowOf(app.getSystemService(UiModeManager.class))
                .setCurrentModeType(Configuration.UI_MODE_TYPE_CAR);
        AppRules.set(app, TestSupport.TELEGRAM, AppMode.MESSAGES);
        controller = Robolectric.buildService(BridgeListener.class).create();
        listener = controller.get();
        settle();
    }

    @After
    public void tearDown() {
        controller.destroy();
    }

    @Test
    public void copiesChosenAppsAndIgnoresTheOthers() throws Exception {
        listener.onNotificationPosted(message("org.telegram.messenger", 1));
        listener.onNotificationPosted(message("com.whatsapp", 2));
        settle();

        assertEquals(1, copies());
    }

    @Test
    public void copiesNothingWhenTheCarIsNotConnected() throws Exception {
        shadowOf(app.getSystemService(UiModeManager.class))
                .setCurrentModeType(Configuration.UI_MODE_TYPE_NORMAL);

        listener.onNotificationPosted(message("org.telegram.messenger", 1));
        settle();

        assertEquals(0, copies());
    }

    @Test
    public void removesOnlyTheCopyOfTheChatReadOnThePhone() throws Exception {
        listener.onNotificationPosted(message("org.telegram.messenger", 1));
        listener.onNotificationPosted(message("org.telegram.messenger", 2));
        listener.onNotificationRemoved(message("org.telegram.messenger", 1));
        settle();

        assertEquals(1, copies());
    }

    private int copies() {
        return app.getSystemService(NotificationManager.class).getActiveNotifications().length;
    }

    /** Waits until the listener has handled everything it was given. */
    private void settle() throws Exception {
        listener.worker.submit(() -> { }).get(5, TimeUnit.SECONDS);
    }

    private StatusBarNotification message(String packageName, int id) {
        Notification notification = new NotificationCompat.Builder(app, "c")
                .setSmallIcon(R.drawable.ic_stat_message)
                .setStyle(new NotificationCompat.MessagingStyle(
                        new Person.Builder().setName("Io").build())
                        .addMessage("Ciao", 1L, new Person.Builder().setName("Marco").build()))
                .build();
        return new StatusBarNotification(packageName, packageName, id, null, Process.myUid(), 0, 0,
                notification, Process.myUserHandle(), 1L);
    }
}
