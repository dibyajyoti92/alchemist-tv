package com.gathin.tvhome;

import android.media.session.PlaybackState;

import java.util.List;

/**
 * Now Playing's rules (Alchemist fork): which media session Home shows and which transport buttons it offers. Only
 * PlaybackState's int and long constants are used (inlined at compile time), so it is tested on the JVM.
 */
final class NowPlaying {
    private NowPlaying() { }

    /** What the rules need from one active session. */
    static final class Session {
        final String pkg;
        final int state;
        final boolean hasTitle;

        Session(String pkg, int state, boolean hasTitle) {
            this.pkg = pkg;
            this.state = state;
            this.hasTitle = hasTitle;
        }
    }

    static boolean playing(int state) {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
    }

    /**
     * The session to show, or -1: a playing one beats a paused one, and among equals the list's order (most recently
     * active first) decides. Stopped, errored and untitled sessions, and Home's own, never show.
     */
    static int choose(List<Session> sessions, String ownPackage) {
        int paused = -1;
        for (int i = 0; i < sessions.size(); i++) {
            Session s = sessions.get(i);
            if (!s.hasTitle || s.pkg == null || s.pkg.equals(ownPackage)) continue;
            if (playing(s.state)) return i;
            if (s.state == PlaybackState.STATE_PAUSED && paused < 0) paused = i;
        }
        return paused;
    }

    /** {previous, play/pause, next}, each shown only when the session supports it. */
    static boolean[] buttons(long actions) {
        boolean playPause = (actions & (PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE)) != 0;
        return new boolean[]{(actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0, playPause,
                (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0};
    }

    /** The ambient screen's line: "♪ Title — Artist", or "♪ Title" without an artist. */
    static String line(String title, String artist) {
        return artist == null || artist.isEmpty() ? "♪ " + title : "♪ " + title + " — " + artist;
    }
}
