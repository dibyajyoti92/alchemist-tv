package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** switch_row pills: the frosted focus grows to 1.08 on a 0.7 spring with a 400 ms sweep; reduced_motion snaps. */
public class PillFocusTest {

    @Test
    public void scalesUpOnFocus() {
        assertEquals(1.08f, PillFocus.targetScale(true), 0f);
        assertEquals(1.0f, PillFocus.targetScale(false), 0f);
    }

    @Test
    public void reducedMotionTurnsAnimationOff() {
        assertTrue(PillFocus.animate(false));
        assertFalse(PillFocus.animate(true));
    }

    @Test
    public void constantsMatchSpec() {
        assertEquals(1.08f, PillFocus.SCALE, 0f);
        assertEquals(0.7f, PillFocus.DAMPING, 0f);
        assertEquals(400L, PillFocus.SWEEP_MS);
    }
}
