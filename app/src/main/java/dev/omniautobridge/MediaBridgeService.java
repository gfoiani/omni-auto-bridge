package dev.omniautobridge;

import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.service.media.MediaBrowserService;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The audio app Android Auto sees. It plays nothing itself: see {@link MediaMirror}. */
public class MediaBridgeService extends MediaBrowserService implements MediaMirror.Output {
    private static final String ROOT = "root";

    private MediaSession session;
    private MediaMirror mirror;

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "OmniAutoBridge");
        session.setCallback(new Commands());
        setSessionToken(session.getSessionToken());
        mirror = new MediaMirror(this, this);
        mirror.start();
        session.setActive(true);
    }

    @Override
    public void onDestroy() {
        mirror.stop();
        session.release();
        super.onDestroy();
    }

    /** What the phone is playing is private: only Android Auto may ask. */
    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        return SetupCheck.ANDROID_AUTO.equals(clientPackageName)
                ? new BrowserRoot(ROOT, null) : null;
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        result.sendResult(ROOT.equals(parentId)
                ? mirror.sources().stream().map(MediaBridgeService::item).collect(Collectors.toList()) : List.of());
    }

    private static MediaBrowser.MediaItem item(MediaMirror.Source source) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder()
                .setMediaId(source.packageName())
                .setTitle(source.appName())
                .setSubtitle(source.title())
                .build(), MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }

    @Override
    public void metadataChanged(MediaMetadata metadata) {
        session.setMetadata(metadata);
    }

    @Override
    public void stateChanged(PlaybackState state) {
        session.setPlaybackState(state);
    }

    @Override
    public void sourcesChanged() {
        notifyChildrenChanged(ROOT);
    }

    /** Passes the car's buttons on to the app that is playing. */
    private final class Commands extends MediaSession.Callback {
        private void send(Consumer<MediaController.TransportControls> command) {
            if (mirror.controls() == null) {
                mirror.start(); // an app may have appeared, or access may have been granted
            }
            MediaController.TransportControls controls = mirror.controls();
            if (controls != null) {
                command.accept(controls);
            }
        }

        @Override
        public void onPlay() {
            send(MediaController.TransportControls::play);
        }

        @Override
        public void onPlayFromMediaId(String mediaId, Bundle extras) {
            mirror.play(mediaId);
        }

        /** The other apps' catalogues are out of reach: resume what is there. */
        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            onPlay();
        }

        @Override
        public void onPause() {
            send(MediaController.TransportControls::pause);
        }

        @Override
        public void onStop() {
            send(MediaController.TransportControls::stop);
        }

        @Override
        public void onSkipToNext() {
            send(MediaController.TransportControls::skipToNext);
        }

        @Override
        public void onSkipToPrevious() {
            send(MediaController.TransportControls::skipToPrevious);
        }

        @Override
        public void onFastForward() {
            send(MediaController.TransportControls::fastForward);
        }

        @Override
        public void onRewind() {
            send(MediaController.TransportControls::rewind);
        }

        @Override
        public void onSeekTo(long position) {
            send(controls -> controls.seekTo(position));
        }
    }
}
