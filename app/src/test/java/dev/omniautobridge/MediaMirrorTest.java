package dev.omniautobridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** The car shows and controls audio from apps that have no Android Auto support. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MediaMirrorTest {
    private static final String RADIO = "com.example.radio";
    private static final String BOOKS = "com.example.books";

    private Application app;
    private MediaMirror mirror;
    private MediaMetadata shownMetadata;
    private PlaybackState shownState;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        TestSupport.install(app, RADIO, "Radio");
        TestSupport.install(app, BOOKS, "Libri");
        mirror = new MediaMirror(app, new MediaMirror.Output() {
            @Override
            public void metadataChanged(MediaMetadata metadata) {
                shownMetadata = metadata;
            }

            @Override
            public void stateChanged(PlaybackState state) {
                shownState = state;
            }

            @Override
            public void sourcesChanged() {
            }
        });
    }

    @Test
    public void theCarExplainsWhatToDoWhenNothingIsPlaying() {
        mirror.start();

        assertEquals(PlaybackState.STATE_ERROR, shownState.getState());
        assertEquals(app.getString(R.string.media_nothing),
                shownState.getErrorMessage().toString());
        assertNull(shownMetadata);
    }

    @Test
    public void titleAndStateComeFromThePlayingApp() {
        playing(RADIO, "Notiziario", PlaybackState.STATE_PLAYING);

        mirror.start();

        assertEquals("Notiziario", shownMetadata.getString(MediaMetadata.METADATA_KEY_TITLE));
        assertEquals(PlaybackState.STATE_PLAYING, shownState.getState());
        assertEquals(1234L, shownState.getPosition());
        assertTrue((shownState.getActions() & PlaybackState.ACTION_SKIP_TO_NEXT) != 0);
        assertTrue((shownState.getActions() & PlaybackState.ACTION_PAUSE) != 0);
    }

    @Test
    public void anotherAppsButtonsWithForeignIconsAreNotCopied() {
        playing(RADIO, "Notiziario", PlaybackState.STATE_PLAYING);

        mirror.start();

        assertTrue(shownState.getCustomActions().isEmpty());
    }

    @Test
    public void theAppThatIsPlayingWinsOverAPausedOne() {
        playing(BOOKS, "Capitolo 1", PlaybackState.STATE_PAUSED);
        playing(RADIO, "Notiziario", PlaybackState.STATE_PLAYING);

        mirror.start();

        assertEquals("Notiziario", shownMetadata.getString(MediaMetadata.METADATA_KEY_TITLE));
    }

    @Test
    public void theCarFollowsWhenAnotherAppTakesOver() {
        MediaController books = playing(BOOKS, "Capitolo 1", PlaybackState.STATE_PLAYING);
        MediaController radio = playing(RADIO, "Notiziario", PlaybackState.STATE_PAUSED);
        mirror.start();

        change(books, PlaybackState.STATE_PAUSED);
        assertEquals("a pause must not switch app", "Capitolo 1",
                shownMetadata.getString(MediaMetadata.METADATA_KEY_TITLE));
        change(radio, PlaybackState.STATE_PLAYING);

        assertEquals("Notiziario", shownMetadata.getString(MediaMetadata.METADATA_KEY_TITLE));
    }

    @Test
    public void appsThatAlreadySupportAndroidAutoAreLeftAlone() {
        playing(app.getPackageName(), "Sé stessa", PlaybackState.STATE_PLAYING);

        mirror.start();

        assertEquals(List.of(), mirror.sources());
    }

    @Test
    public void sessionsWithoutAnyContentAreNotOffered() throws Exception {
        controller(RADIO); // for example the phone's own call session
        playing(BOOKS, "Capitolo 1", PlaybackState.STATE_PAUSED);

        mirror.start();

        assertEquals(1, mirror.sources().size());
        assertEquals("Libri", mirror.sources().get(0).appName());
        assertEquals("Capitolo 1", mirror.sources().get(0).title());
    }

    @Test
    public void aTrackWithoutTitleShowsTheAppName() {
        MediaController radio = controller(RADIO);
        shadowOf(radio).setPlaybackState(state(PlaybackState.STATE_PLAYING));

        mirror.start();

        assertEquals("Radio", shownMetadata.getString(MediaMetadata.METADATA_KEY_TITLE));
    }

    @Test
    public void stoppingLeavesNoCallbackBehind() {
        MediaController radio = playing(RADIO, "Notiziario", PlaybackState.STATE_PLAYING);
        mirror.start();
        assertNotEquals(0, shadowOf(radio).getCallbacks().size());

        mirror.stop();

        assertEquals(0, shadowOf(radio).getCallbacks().size());
    }

    @Test
    public void onlyAndroidAutoCanSeeWhatIsPlaying() {
        MediaBridgeService service = Robolectric.buildService(MediaBridgeService.class)
                .create().get();

        assertNotNull(service.getSessionToken());
        assertNotNull(service.onGetRoot(SetupCheck.ANDROID_AUTO, 0, null));
        assertNull(service.onGetRoot("com.example.spy", 0, new Bundle()));
    }

    private MediaController playing(String packageName, String title, int state) {
        MediaController controller = controller(packageName);
        shadowOf(controller).setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title).build());
        shadowOf(controller).setPlaybackState(state(state));
        return controller;
    }

    private MediaController controller(String packageName) {
        MediaController controller = new MediaController(app,
                new MediaSession(app, packageName).getSessionToken());
        shadowOf(controller).setPackageName(packageName);
        shadowOf(app.getSystemService(MediaSessionManager.class)).addController(controller);
        return controller;
    }

    private static void change(MediaController controller, int state) {
        shadowOf(controller).setPlaybackState(state(state));
        shadowOf(controller).executeOnPlaybackStateChanged(state(state));
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    private static PlaybackState state(int state) {
        return new PlaybackState.Builder()
                .setState(state, 1234L, 1f)
                .setActions(PlaybackState.ACTION_SKIP_TO_NEXT)
                .addCustomAction("like", "Mi piace", android.R.drawable.star_on)
                .build();
    }
}
