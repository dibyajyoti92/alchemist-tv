package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WeatherMotionTest {
    @Test public void sunTurnsOncePer24s() {
        assertEquals(0f, WeatherMotion.sunAngle(0), 0.001f);
        assertEquals(90f, WeatherMotion.sunAngle(6000), 0.001f);
        assertEquals(180f, WeatherMotion.sunAngle(12000), 0.001f);
        assertEquals(0f, WeatherMotion.sunAngle(24000), 0.001f);
        assertEquals(90f, WeatherMotion.sunAngle(30000), 0.001f);
    }

    @Test public void cloudDriftStaysWithin2dp() {
        assertEquals(0f, WeatherMotion.cloudDrift(0), 0.001f);
        assertEquals(2f, WeatherMotion.cloudDrift(1500), 0.001f);    // a quarter of the 6 s period
        assertEquals(-2f, WeatherMotion.cloudDrift(4500), 0.001f);
        assertEquals(0f, WeatherMotion.cloudDrift(6000), 0.001f);
        for (long ms = 0; ms < 20000; ms += 37) {
            float d = WeatherMotion.cloudDrift(ms);
            assertTrue(d >= -2f && d <= 2f);
        }
    }

    @Test public void rainDropsAreStaggeredAndWrap() {
        assertEquals(0f, WeatherMotion.rainDropY(0, 0, 3), 0.001f);
        assertEquals(1f / 3, WeatherMotion.rainDropY(0, 1, 3), 0.001f);
        assertEquals(2f / 3, WeatherMotion.rainDropY(0, 2, 3), 0.001f);
        assertEquals(0.5f, WeatherMotion.rainDropY(450, 0, 3), 0.001f);
        assertEquals(0f, WeatherMotion.rainDropY(900, 0, 3), 0.001f);    // one fall per 900 ms
        assertEquals(1f / 3 + 0.5f, WeatherMotion.rainDropY(450, 1, 3), 0.001f);
        assertEquals(2f / 3 + 0.5f - 1f, WeatherMotion.rainDropY(450, 2, 3), 0.001f);   // wrapped to the top
        for (long ms = 0; ms < 5000; ms += 13) {
            for (int i = 0; i < 4; i++) {
                float y = WeatherMotion.rainDropY(ms, i, 4);
                assertTrue(y >= 0f && y < 1f);
            }
        }
    }

    @Test public void lightningDoubleFlash() {
        for (long base = 0; base <= 8000; base += 4000) {
            assertTrue(WeatherMotion.lightningOn(base));
            assertTrue(WeatherMotion.lightningOn(base + 79));
            assertFalse(WeatherMotion.lightningOn(base + 100));
            assertTrue(WeatherMotion.lightningOn(base + 160));
            assertTrue(WeatherMotion.lightningOn(base + 239));
            assertFalse(WeatherMotion.lightningOn(base + 240));
            assertFalse(WeatherMotion.lightningOn(base + 500));
            assertFalse(WeatherMotion.lightningOn(base + 3999));
        }
    }
}
