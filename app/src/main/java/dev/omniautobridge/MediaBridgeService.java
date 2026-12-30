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
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The screen Android Auto gives this app: other apps' audio, see {@link MediaMirror}, and the chats
 * to write to, see {@link WriteTo}. It plays nothing itself.
 */
public class MediaBridgeService extends MediaBrowserService implements MediaMirror.Output {
    private static final String ROOT = "root";
    private static final String WRITE = "write";
    private static final String AUDIO = "audio";
    private static final String NOTHING = "nothing";
    private static final Set<String> ASSISTANTS = Set.of(
            "com.google.android.googlequicksearchbox", "com.google.android.apps.bard");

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
        ChatBook.setListener(() -> notifyChildrenChanged(WRITE));
        session.setActive(true);
    }

    @Override
    public void onDestroy() {
        ChatBook.setListener(null);
        mirror.stop();
        session.release();
        super.onDestroy();
    }

    /** What the phone is playing and who writes to it is private: only Google's car apps may ask. */
    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        String[] callers = getPackageManager().getPackagesForUid(clientUid);
        if (callers == null || !List.of(callers).contains(clientPackageName)) {
            return null;
        }
        if (SetupCheck.ANDROID_AUTO.equals(clientPackageName)) {
            return new BrowserRoot(ROOT, null);
        }
        // An assistant must connect to pass on "play Telegram Anna on Omni". It gets no list of chats.
        return ASSISTANTS.contains(clientPackageName) ? new BrowserRoot(NOTHING, null) : null;
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        result.sendResult(childrenFor(getCurrentBrowserInfo().getPackageName(), parentId));
    }

    /** A caller may ask for folders it was never shown, so its identity counts here too. */
    List<MediaBrowser.MediaItem> childrenFor(String caller, String parentId) {
        return SetupCheck.ANDROID_AUTO.equals(caller) ? children(parentId) : List.of();
    }

    /** Android Auto shows the folders at the top as tabs and may hide anything else there. */
    List<MediaBrowser.MediaItem> children(String parentId) {
        return switch (parentId) {
            case ROOT -> List.of(folder(WRITE, R.string.write_folder),
                    folder(AUDIO, R.string.audio_folder));
            case AUDIO -> mirror.sources().stream()
                    .map(source -> playable(source.packageName(), source.appName(), source.title()))
                    .collect(Collectors.toList());
            case WRITE -> chats();
            default -> List.of();
        };
    }

    private List<MediaBrowser.MediaItem> chats() {
        List<MediaBrowser.MediaItem> chats = ChatBook.all(this).stream()
                .map(chat -> playable(WriteTo.key(chat), chat.name(), null))
                .collect(Collectors.toList());
        return chats.isEmpty()
                ? List.of(playable(NOTHING, getString(R.string.write_empty), null)) : chats;
    }

    private MediaBrowser.MediaItem folder(String id, int title) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder()
                .setMediaId(id).setTitle(getString(title)).build(),
                MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowser.MediaItem playable(String id, String title, String subtitle) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder()
                .setMediaId(id).setTitle(title).setSubtitle(subtitle).build(),
                MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }

    /** The driver tapped something in the lists. */
    void choose(String mediaId) {
        if (NOTHING.equals(mediaId)) {
            mirror.explain(getString(R.string.write_empty));
        } else if (WriteTo.isPrompt(mediaId)) {
            // Every connected app reads this text, the assistant included: no names here.
            mirror.explain(getString(WriteTo.ask(this, mediaId)
                    ? R.string.write_open : R.string.write_gone));
        } else {
            mirror.play(mediaId);
        }
    }

    /**
     * The only words an assistant passes on to an app like this one are those of "play … on Omni".
     * A chat's name asks what to write; nothing is sent until the driver answers.
     */
    boolean writeToSomeoneNamedIn(String request) {
        ChatBook.Chat chat = ChatBook.find(this, request);
        if (chat != null) {
            choose(WriteTo.key(chat));
            return true;
        }
        if (ChatBook.namesAnApp(this, request)) {
            mirror.explain(getString(R.string.write_gone));
            return true;
        }
        return false;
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
        notifyChildrenChanged(AUDIO);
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
            choose(mediaId);
        }

        /** The other apps' catalogues are out of reach: resume what is there. */
        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            if (!writeToSomeoneNamedIn(query)) {
                onPlay();
            }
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
