package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TastemakerSyncTest {
    private static final long NOW = 1_800_000_000_000L;

    @Test public void dueWhenNothingCached() {
        assertTrue(TastemakerSync.due(NOW, NOW, false, false));
    }

    @Test public void dueAgainAtOnceWhenCapped() {
        assertTrue(TastemakerSync.due(NOW, NOW - 60_000, true, true));
    }

    @Test public void notDueWithinSixHours() {
        assertFalse(TastemakerSync.due(NOW, NOW - 5 * 3600_000L, false, true));
    }

    @Test public void dueAfterSixHours() {
        assertTrue(TastemakerSync.due(NOW, NOW - 6 * 3600_000L, false, true));
    }

    @Test public void cappedOnlyWhenProgressWasMade() {
        assertTrue(TastemakerSync.keepCapped(true, true, true));
        assertFalse(TastemakerSync.keepCapped(true, true, false));
        assertFalse(TastemakerSync.keepCapped(false, true, true));
        assertFalse(TastemakerSync.keepCapped(true, false, true));
    }

    @Test public void rebuildOnlyWhenRevisionMoved() {
        assertFalse(TastemakerSync.rebuildNeeded(3, 3));
        assertTrue(TastemakerSync.rebuildNeeded(3, 4));
    }
}
