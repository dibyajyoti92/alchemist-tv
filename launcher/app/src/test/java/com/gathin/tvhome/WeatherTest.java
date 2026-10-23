package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WeatherTest {
    @Test public void mapsWmoCodes() {
        assertEquals(Weather.Sky.CLEAR, Weather.sky(0));
        assertEquals(Weather.Sky.CLEAR, Weather.sky(1));
        assertEquals(Weather.Sky.CLOUDS, Weather.sky(2));
        assertEquals(Weather.Sky.CLOUDS, Weather.sky(3));
        assertEquals(Weather.Sky.FOG, Weather.sky(45));
        assertEquals(Weather.Sky.FOG, Weather.sky(48));
        assertEquals(Weather.Sky.RAIN, Weather.sky(51));
        assertEquals(Weather.Sky.RAIN, Weather.sky(63));
        assertEquals(Weather.Sky.RAIN, Weather.sky(67));
        assertEquals(Weather.Sky.RAIN, Weather.sky(80));
        assertEquals(Weather.Sky.RAIN, Weather.sky(81));
        assertEquals(Weather.Sky.RAIN, Weather.sky(82));
        assertEquals(Weather.Sky.STORM, Weather.sky(95));
        assertEquals(Weather.Sky.STORM, Weather.sky(99));
        assertEquals(Weather.Sky.CLOUDS, Weather.sky(71));
    }

    @Test public void parsesCurrentReading() {
        Weather.Reading r = Weather.parse("{\"current\":{\"temperature_2m\":27.4,\"weather_code\":3}}");
        assertNotNull(r);
        assertEquals(27.4, r.temperature, 0.0001);
        assertEquals(3, r.code);
    }

    @Test public void missingFieldsGiveNull() {
        assertNull(Weather.parse("{\"current\":{}}"));
        assertNull(Weather.parse("{"));
        assertNull(Weather.parse("{}"));
        assertNull(Weather.parse("{\"current\":{\"temperature_2m\":null,\"weather_code\":3}}"));
        assertNull(Weather.parse("{\"current\":{\"temperature_2m\":27.4,\"weather_code\":null}}"));
        assertNull(Weather.parse("{\"current\":{\"temperature_2m\":27.4}}"));
    }

    @Test public void labelsRoundAndNeverMinusZero() {
        assertEquals("27°", Weather.label(27.4));
        assertEquals("28°", Weather.label(27.5));
        assertEquals("0°", Weather.label(-0.4));
        assertEquals("-3°", Weather.label(-3.2));
    }

    @Test public void staleAfterThreeHours() {
        long now = 10_000_000_000L;
        assertTrue(Weather.stale(now, now - 3 * 3600_000L));
        assertFalse(Weather.stale(now, now - 2 * 3600_000L));
    }
}
