package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class NowPlayingTest {
    private static NowPlaying.Session s(String pkg, int state) {
        return new NowPlaying.Session(pkg, state, true);
    }

    @Test
    public void playingBeatsPaused() {
        assertEquals(1, NowPlaying.choose(Arrays.asList(
                s("com.spotify.tv.android", PlaybackState.STATE_PAUSED),
                s("com.google.android.youtube.tvmusic", PlaybackState.STATE_PLAYING)), "com.gathin.tvhome"));
    }

    @Test
    public void firstPausedWinsAmongPaused() {
        assertEquals(0, NowPlaying.choose(Arrays.asList(
                s("a", PlaybackState.STATE_PAUSED), s("b", PlaybackState.STATE_PAUSED)), "own"));
    }

    @Test
    public void skipsStoppedErrorUntitledAndOwnPackage() {
        assertEquals(-1, NowPlaying.choose(Arrays.asList(
                s("a", PlaybackState.STATE_STOPPED),
                s("b", PlaybackState.STATE_ERROR),
                s("c", PlaybackState.STATE_NONE),
                new NowPlaying.Session("d", PlaybackState.STATE_PLAYING, false),
                s("own", PlaybackState.STATE_PLAYING)), "own"));
        assertEquals(-1, NowPlaying.choose(Collections.<NowPlaying.Session>emptyList(), "own"));
    }

    @Test
    public void bufferingCountsAsPlaying() {
        assertTrue(NowPlaying.playing(PlaybackState.STATE_BUFFERING));
        assertTrue(NowPlaying.playing(PlaybackState.STATE_PLAYING));
        assertFalse(NowPlaying.playing(PlaybackState.STATE_PAUSED));
        assertEquals(1, NowPlaying.choose(Arrays.asList(
                s("a", PlaybackState.STATE_PAUSED), s("b", PlaybackState.STATE_BUFFERING)), "own"));
    }

    @Test
    public void buttonsFollowActions() {
        long all = PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT;
        assertArrayEquals(new boolean[]{true, true, true}, NowPlaying.buttons(all));
        assertArrayEquals(new boolean[]{false, true, false}, NowPlaying.buttons(PlaybackState.ACTION_PLAY));
        assertArrayEquals(new boolean[]{false, true, false}, NowPlaying.buttons(PlaybackState.ACTION_PAUSE));
        assertArrayEquals(new boolean[]{false, false, false}, NowPlaying.buttons(0));
    }

    @Test
    public void lineWithAndWithoutArtist() {
        assertEquals("♪ Blinding Lights — The Weeknd", NowPlaying.line("Blinding Lights", "The Weeknd"));
        assertEquals("♪ Blinding Lights", NowPlaying.line("Blinding Lights", ""));
        assertEquals("♪ Blinding Lights", NowPlaying.line("Blinding Lights", null));
    }

    @Test
    public void inBetweenStatesKeepTheCard() {
        // Skipping, seeking or connecting between tracks counts as playing, so the card never blinks out on ⏭.
        for (int state : new int[]{PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM, PlaybackState.STATE_FAST_FORWARDING,
                PlaybackState.STATE_REWINDING, PlaybackState.STATE_CONNECTING}) {
            assertTrue("state " + state, NowPlaying.playing(state));
            assertEquals(0, NowPlaying.choose(Arrays.asList(s("a", state)), "own"));
        }
    }

    @Test
    public void firstShownButton() {
        assertEquals(1, NowPlaying.firstShown(new boolean[]{true, true, true}, 1));
        assertEquals(0, NowPlaying.firstShown(new boolean[]{true, false, true}, 1));
        assertEquals(2, NowPlaying.firstShown(new boolean[]{false, false, true}, 1));
        assertEquals(-1, NowPlaying.firstShown(new boolean[]{false, false, false}, 1));
    }
}
