package dev.omniautobridge;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Follows the audio of apps that have no Android Auto support. Those apps keep playing the sound
 * themselves; this class only copies what they say about it and passes commands back.
 *
 * <p>Runs on the main thread only.
 */
final class MediaMirror {
    /** Where the car reads from. */
    interface Output {
        /** @param metadata null when there is nothing to show */
        void metadataChanged(MediaMetadata metadata);

        void stateChanged(PlaybackState state);

        void sourcesChanged();
    }

    /** An app whose audio the car can control. */
    record Source(String packageName, String appName, String title) {
    }

    private static final String TAG = "MediaMirror";
    private static final long ALWAYS_AVAILABLE = PlaybackState.ACTION_PLAY
            | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
            | PlaybackState.ACTION_PLAY_FROM_SEARCH;
    private static final long COPIED_ACTIONS = PlaybackState.ACTION_SKIP_TO_NEXT
            | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_SEEK_TO
            | PlaybackState.ACTION_FAST_FORWARD
            | PlaybackState.ACTION_REWIND
            | PlaybackState.ACTION_STOP;

    private final Context context;
    private final Output output;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MediaSessionManager manager;
    private final ComponentName listener;
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::follow;

    private List<Watch> watches = List.of();
    private Watch current;
    private boolean started;

    MediaMirror(Context context, Output output) {
        this.context = context;
        this.output = output;
        this.manager = context.getSystemService(MediaSessionManager.class);
        this.listener = new ComponentName(context, BridgeListener.class);
    }

    /** Safe to call again, for example after the user grants notification access. */
    void start() {
        try {
            if (!started) {
                manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler);
                started = true;
            }
            follow(manager.getActiveSessions(listener));
        } catch (SecurityException e) {
            Log.w(TAG, "Notification access is off: other apps' audio cannot be read", e);
            output.stateChanged(problem(context.getString(R.string.media_no_access)));
        }
    }

    void stop() {
        if (started) {
            manager.removeOnActiveSessionsChangedListener(sessionsListener);
            started = false;
        }
        watches.forEach(Watch::release);
        watches = List.of();
        current = null;
    }

    List<Source> sources() {
        return watches.stream().filter(Watch::hasContent).map(Watch::source).collect(Collectors.toList());
    }

    /** What the car's buttons control, or null when no app is available. */
    MediaController.TransportControls controls() {
        return current == null ? null : current.controller.getTransportControls();
    }

    /** Plays the app the driver picked and pauses the one that was playing. */
    void play(String packageName) {
        Watch chosen = watches.stream()
                .filter(watch -> watch.controller.getPackageName().equals(packageName))
                .findFirst().orElse(null);
        if (chosen == null) {
            return;
        }
        if (current != null && current != chosen && current.isPlaying()) {
            current.controller.getTransportControls().pause();
        }
        current = chosen;
        publish();
        chosen.controller.getTransportControls().play();
    }

    /** Shows a text in the place of the audio, unless there is audio. */
    void explain(String text) {
        if (current == null) {
            output.stateChanged(problem(text));
        }
    }

    private void follow(List<MediaController> controllers) {
        String previous = current == null ? null : current.controller.getPackageName();
        watches.forEach(Watch::release);
        List<Watch> found = new ArrayList<>();
        for (MediaController controller : controllers == null
                ? List.<MediaController>of() : controllers) {
            if (needsBridge(controller.getPackageName())) {
                found.add(new Watch(controller));
            }
        }
        watches = List.copyOf(found);
        current = watches.stream()
                .filter(watch -> watch.controller.getPackageName().equals(previous))
                .findFirst().orElse(null);
        current = pick();
        publish();
        output.sourcesChanged();
    }

    /** Apps with their own Android Auto support are already in the car. */
    private boolean needsBridge(String packageName) {
        return !context.getPackageName().equals(packageName)
                && !InstalledApp.supportsCar(context, packageName, InstalledApp.CAR_MEDIA);
    }

    /** Changes app only when another one plays and the current one does not. */
    private Watch pick() {
        if (current != null && current.isPlaying()) {
            return current;
        }
        return watches.stream().filter(Watch::isPlaying).findFirst()
                .orElseGet(() -> current != null && current.hasContent() ? current
                        : watches.stream().filter(Watch::hasContent).findFirst().orElse(null));
    }

    private void publish() {
        publishMetadata();
        publishState();
    }

    private void publishMetadata() {
        output.metadataChanged(current == null ? null : current.metadata());
    }

    private void publishState() {
        output.stateChanged(current == null
                ? problem(context.getString(R.string.media_nothing))
                : copy(current.controller.getPlaybackState()));
    }

    private static PlaybackState problem(String message) {
        return new PlaybackState.Builder()
                .setState(PlaybackState.STATE_ERROR, 0, 0)
                .setActions(ALWAYS_AVAILABLE)
                .setErrorMessage(message)
                .build();
    }

    /** Leaves out custom buttons: their icons live in the other app and the car cannot load them. */
    private static PlaybackState copy(PlaybackState state) {
        if (state == null) {
            return new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PAUSED, 0, 0)
                    .setActions(ALWAYS_AVAILABLE).build();
        }
        return new PlaybackState.Builder()
                .setState(state.getState(), state.getPosition(), state.getPlaybackSpeed(),
                        state.getLastPositionUpdateTime())
                .setBufferedPosition(state.getBufferedPosition())
                .setActions(ALWAYS_AVAILABLE | (state.getActions() & COPIED_ACTIONS))
                .setErrorMessage(state.getErrorMessage())
                .build();
    }

    /** One app's session, for as long as it is active. */
    private final class Watch extends MediaController.Callback {
        final MediaController controller;

        Watch(MediaController controller) {
            this.controller = controller;
            controller.registerCallback(this, handler);
        }

        void release() {
            controller.unregisterCallback(this);
        }

        boolean isPlaying() {
            PlaybackState state = controller.getPlaybackState();
            if (state == null) {
                return false;
            }
            return switch (state.getState()) {
                case PlaybackState.STATE_PLAYING,
                     PlaybackState.STATE_BUFFERING,
                     PlaybackState.STATE_CONNECTING,
                     PlaybackState.STATE_FAST_FORWARDING,
                     PlaybackState.STATE_REWINDING,
                     PlaybackState.STATE_SKIPPING_TO_NEXT,
                     PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                     PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true;
                default -> false;
            };
        }

        /** Some sessions only catch headset buttons, like the one the phone opens for calls. */
        boolean hasContent() {
            return controller.getMetadata() != null || controller.getPlaybackState() != null;
        }

        MediaMetadata metadata() {
            MediaMetadata metadata = controller.getMetadata();
            MediaMetadata.Builder copy = metadata == null
                    ? new MediaMetadata.Builder() : new MediaMetadata.Builder(metadata);
            return copy.putString(MediaMetadata.METADATA_KEY_TITLE, title(metadata)).build();
        }

        Source source() {
            return new Source(controller.getPackageName(), appName(),
                    title(controller.getMetadata()));
        }

        private String title(MediaMetadata metadata) {
            CharSequence title = metadata == null ? null : metadata.getDescription().getTitle();
            return title == null || title.length() == 0 ? appName() : title.toString();
        }

        private String appName() {
            return InstalledApp.labelOrPackage(context, controller.getPackageName());
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            Watch next = pick();
            if (next != current) {
                current = next;
                publish();
            } else if (this == current) {
                publishState();
            }
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            if (current == null) {
                current = pick();
                publishState();
            }
            if (this == current) {
                publishMetadata();
            }
            output.sourcesChanged();
        }

        @Override
        public void onSessionDestroyed() {
            release();
            watches = watches.stream().filter(watch -> watch != this).collect(Collectors.toList());
            if (this == current) {
                current = null;
                current = pick();
                publish();
            }
            output.sourcesChanged();
        }
    }
}
