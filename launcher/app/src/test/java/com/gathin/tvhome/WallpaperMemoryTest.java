package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.Test;

public class WallpaperMemoryTest {
    private static final List<String> FIVE = Arrays.asList("wh-a1b2.jpg", "wh-c3d4.jpg", "wn-e5f6.jpg", "tm-x.jpg", "tm-y.jpg");

    @Test
    public void everyPictureOnceBeforeAnyRepeat() {
        Set<String> seen = new HashSet<>();
        Random random = new Random(3);
        String current = "";
        Set<String> round = new HashSet<>();
        for (int i = 0; i < FIVE.size(); i++) {
            current = WallpaperMemory.next(FIVE, seen, current, random);
            assertTrue("repeat within a round: " + current, round.add(current));
            seen.add(current);
        }
        assertEquals(new HashSet<>(FIVE), round);
        // The deck is spent: a new round starts and never opens with the picture on screen.
        String first = WallpaperMemory.next(FIVE, seen, current, random);
        assertFalse(first.equals(current));
        assertTrue(seen.isEmpty());
    }

    @Test
    public void nothingElseToShow() {
        assertNull(WallpaperMemory.next(Arrays.asList("wh-a1b2.jpg"), new HashSet<>(), "wh-a1b2.jpg", new Random()));
    }

    @Test
    public void secondSkipBans() {
        Map<String, Integer> skips = new HashMap<>();
        assertFalse(WallpaperMemory.skip(skips, "wh-a1b2.jpg"));
        assertTrue(WallpaperMemory.skip(skips, "wh-a1b2.jpg"));
        assertFalse(WallpaperMemory.skip(skips, "tm-x.jpg"));
    }

    @Test
    public void onlyQuickPressesAreSkips() {
        assertTrue(WallpaperMemory.isSkip(5_000));
        assertFalse(WallpaperMemory.isSkip(90_000));
        assertFalse(WallpaperMemory.isSkip(-1));
    }

    @Test
    public void wallhavenIdsFromFileNames() {
        assertEquals("a1b2", WallpaperMemory.wallhavenId("wh-a1b2.jpg"));
        assertEquals("e5f6", WallpaperMemory.wallhavenId("wn-e5f6.jpg"));
        assertNull(WallpaperMemory.wallhavenId("tm-x.jpg"));
    }

    @Test
    public void fetchedHistoryKeepsTheNewest() {
        List<String> out = WallpaperMemory.appendFetched(Arrays.asList("a", "b", "c"), Arrays.asList("d", "b"), 3);
        assertEquals(Arrays.asList("c", "d", "b"), out);
    }

    @Test
    public void tastemakerIsNeverBanned() {
        org.junit.Assert.assertFalse(WallpaperMemory.bannable("tm-79e5223a-fa43-4180-8698-24b80f77f314.jpg"));
        org.junit.Assert.assertTrue(WallpaperMemory.bannable("wh-nmxg7y.jpg"));
        org.junit.Assert.assertTrue(WallpaperMemory.bannable("wn-abc123.jpg"));
    }

    @Test
    public void oldTastemakerBansAreIgnored() {
        // Bans recorded before Tastemaker was exempt must not keep its small gallery off the TV.
        java.util.Set<String> stored = new java.util.HashSet<>(java.util.Arrays.asList(
                "tm-79e5223a-fa43-4180-8698-24b80f77f314.jpg", "wh-nmxg7y.jpg"));
        org.junit.Assert.assertEquals(java.util.Collections.singleton("wh-nmxg7y.jpg"), WallpaperMemory.onlyBannable(stored));
    }
}
