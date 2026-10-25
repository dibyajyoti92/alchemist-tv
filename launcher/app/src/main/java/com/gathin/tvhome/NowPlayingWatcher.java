package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Follows the TV's media sessions for Home's Now Playing card (Alchemist fork). Needs MediaListener enabled; without
 * it the session list is refused and the card simply never shows. Runs on the main thread while Home is resumed.
 */
final class NowPlayingWatcher {
    private static final String TAG = "TvHome.NowPlaying";
    private static final int ART_PX = 192;
    private static boolean warned;

    /** What Home shows; the consumer gets null when nothing should. art is null when the session has none. */
    static final class Snapshot {
        final String pkg, appLabel, title, artist;
        final Bitmap art;
        final boolean playing;
        final boolean[] buttons;

        Snapshot(String pkg, String appLabel, String title, String artist, Bitmap art, boolean playing, boolean[] buttons) {
            this.pkg = pkg;
            this.appLabel = appLabel;
            this.title = title;
            this.artist = artist;
            this.art = art;
            this.playing = playing;
            this.buttons = buttons;
        }
    }

    private final Context context;
    private final Handler handler;
    private final Consumer<Snapshot> out;
    private final ComponentName listener;
    private MediaSessionManager sessions;
    private MediaController chosen;
    /** Every active session is watched, not only the one shown: one that starts playing must take over at once. */
    private final java.util.Map<android.media.session.MediaSession.Token, MediaController> watched = new java.util.HashMap<>();
    private Snapshot current;
    private boolean started;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::choose;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
        @Override public void onSessionDestroyed() { refresh(); }
    };

    NowPlayingWatcher(Context context, Handler handler, Consumer<Snapshot> out) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        this.out = out;
        listener = new ComponentName(this.context, MediaListener.class);
    }

    void start() {
        if (started) return;
        sessions = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (sessions == null) return;
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler);
            started = true;
            choose(sessions.getActiveSessions(listener));
        } catch (SecurityException e) {
            // MediaListener is not enabled: no Now Playing, everything else as usual.
            if (!warned) Log.i(TAG, "media sessions not readable; enable MediaListener to show Now Playing");
            warned = true;
        }
    }

    void stop() {
        if (!started) return;
        started = false;
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged);
        for (MediaController c : watched.values()) c.unregisterCallback(callback);
        watched.clear();
        chosen = null;
        publish(null);
    }

    Snapshot current() {
        return current;
    }

    void previous() {
        if (chosen != null) chosen.getTransportControls().skipToPrevious();
    }

    void playPause() {
        if (chosen == null) return;
        if (current != null && current.playing) chosen.getTransportControls().pause();
        else chosen.getTransportControls().play();
    }

    void next() {
        if (chosen != null) chosen.getTransportControls().skipToNext();
    }

    private void refresh() {
        if (!started) return;
        try {
            choose(sessions.getActiveSessions(listener));
        } catch (SecurityException e) {
            stop();   // the listener was turned off while Home was up
        }
    }

    private void choose(List<MediaController> controllers) {
        if (!started) return;
        if (controllers == null) controllers = Collections.emptyList();
        List<NowPlaying.Session> list = new ArrayList<>();
        for (MediaController c : controllers) {
            PlaybackState state = c.getPlaybackState();
            list.add(new NowPlaying.Session(c.getPackageName(), state == null ? PlaybackState.STATE_NONE : state.getState(),
                    !text(c.getMetadata(), MediaMetadata.METADATA_KEY_TITLE).isEmpty()));
        }
        watch(controllers);
        int index = NowPlaying.choose(list, context.getPackageName());
        chosen = index < 0 ? null : controllers.get(index);
        publish(chosen == null ? null : snapshot(chosen));
    }

    /** Callbacks on exactly the active sessions: new ones registered, gone ones released. */
    private void watch(List<MediaController> controllers) {
        java.util.Set<android.media.session.MediaSession.Token> now = new java.util.HashSet<>();
        for (MediaController c : controllers) {
            now.add(c.getSessionToken());
            if (!watched.containsKey(c.getSessionToken())) {
                c.registerCallback(callback, handler);
                watched.put(c.getSessionToken(), c);
            }
        }
        java.util.Iterator<java.util.Map.Entry<android.media.session.MediaSession.Token, MediaController>> it =
                watched.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<android.media.session.MediaSession.Token, MediaController> e = it.next();
            if (!now.contains(e.getKey())) {
                e.getValue().unregisterCallback(callback);
                it.remove();
            }
        }
    }

    private Snapshot snapshot(MediaController c) {
        MediaMetadata m = c.getMetadata();
        PlaybackState state = c.getPlaybackState();
        String artist = text(m, MediaMetadata.METADATA_KEY_ARTIST);
        if (artist.isEmpty()) artist = text(m, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        Bitmap art = null;
        if (m != null) {
            for (String key : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
                art = m.getBitmap(key);
                if (art != null) break;
            }
        }
        if (art != null && (art.getWidth() > ART_PX || art.getHeight() > ART_PX)) {
            float scale = (float) ART_PX / Math.max(art.getWidth(), art.getHeight());
            art = Bitmap.createScaledBitmap(art, Math.max(1, Math.round(art.getWidth() * scale)),
                    Math.max(1, Math.round(art.getHeight() * scale)), true);
        }
        String label = c.getPackageName();
        try {
            PackageManager pm = context.getPackageManager();
            label = pm.getApplicationLabel(pm.getApplicationInfo(c.getPackageName(), 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            // keep the package name
        }
        int s = state == null ? PlaybackState.STATE_NONE : state.getState();
        return new Snapshot(c.getPackageName(), label, text(m, MediaMetadata.METADATA_KEY_TITLE), artist, art,
                NowPlaying.playing(s), NowPlaying.buttons(state == null ? 0 : state.getActions()));
    }

    private static String text(MediaMetadata m, String key) {
        CharSequence value = m == null ? null : m.getText(key);
        return value == null ? "" : value.toString().trim();
    }

    private void publish(Snapshot snapshot) {
        current = snapshot;
        out.accept(snapshot);
    }
}
