package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import java.util.Random;

import org.junit.Test;

public class AmbientTest {

    @Test
    public void driftStaysInsideTheArea() {
        Random r = new Random(7);
        boolean movedX = false, movedY = false;
        for (int i = 0; i < 10_000; i++) {
            int[] p = Ambient.offset(r, 600, 240);
            assertTrue(p[0] >= 0 && p[0] <= 600);
            assertTrue(p[1] >= 0 && p[1] <= 240);
            movedX |= p[0] > 0;
            movedY |= p[1] > 0;
        }
        assertTrue(movedX && movedY);
        assertArrayEquals(new int[]{0, 0}, Ambient.offset(r, 0, 0));
        assertArrayEquals(new int[]{0, 0}, Ambient.offset(r, -50, -1));
    }

    @Test
    public void wakeKeyIsEaten() {
        assertTrue(Ambient.consumes(true, KeyEvent.ACTION_DOWN));
        assertTrue(Ambient.consumes(true, KeyEvent.ACTION_UP));
        assertFalse(Ambient.consumes(false, KeyEvent.ACTION_DOWN));
        assertFalse(Ambient.consumes(false, KeyEvent.ACTION_UP));
    }

    @Test
    public void startsOnlyWhenNothingElseIsOpen() {
        assertTrue(Ambient.mayStart(true, true, false));
        assertFalse(Ambient.mayStart(false, true, false));
        assertFalse(Ambient.mayStart(true, false, false));
        assertFalse(Ambient.mayStart(true, true, true));
    }

    @Test
    public void overlayFitsTheScreenAtItsFurthestDrift() {
        // The Q1 is 1920 px at density 2: 960 dp wide. The widest line (the track) must end inside it.
        assertTrue(Ambient.MARGIN_DP + Ambient.ROOM_X_DP + Ambient.LINE_MAX_DP <= 960 - Ambient.MARGIN_DP);
    }
}
