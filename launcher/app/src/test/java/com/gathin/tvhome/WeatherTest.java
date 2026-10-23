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

    private static final String WEEK = "{\"current\":{\"temperature_2m\":22.4,\"weather_code\":61,"
            + "\"apparent_temperature\":23.9,\"relative_humidity_2m\":81,\"wind_speed_10m\":11.2,\"is_day\":0},"
            + "\"daily\":{\"time\":[\"2026-10-23\",\"2026-10-24\",\"2026-10-25\"],"
            + "\"weather_code\":[61,3,null],\"temperature_2m_max\":[27.1,28.4,29],"
            + "\"temperature_2m_min\":[19.6,20.2,20],\"precipitation_probability_max\":[80,null,10]}}";

    @Test public void parsesTheWeek() {
        Weather.Forecast f = Weather.parseForecast(WEEK);
        org.junit.Assert.assertNotNull(f);
        assertEquals(22.4, f.now.temperature, 1e-9);
        assertEquals(81, f.humidity);
        assertEquals(23.9, f.feels, 1e-9);
        org.junit.Assert.assertFalse(f.day);
        assertEquals(2, f.days.size());   // the day with a null code is left out
        assertEquals(80, f.days.get(0).rainPct);
        assertEquals(0, f.days.get(1).rainPct);   // null rain chance reads as 0
        assertEquals(java.time.LocalDate.of(2026, 10, 24), f.days.get(1).date);
    }

    @Test public void forecastWithoutCurrentIsNull() {
        org.junit.Assert.assertNull(Weather.parseForecast("{\"daily\":{}}"));
        Weather.Forecast bare = Weather.parseForecast("{\"current\":{\"temperature_2m\":20,\"weather_code\":0}}");
        assertTrue(bare.days.isEmpty());
        assertTrue(Double.isNaN(bare.feels));
        assertEquals(-1, bare.humidity);
    }

    @Test public void todayAndShortDayNames() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 10, 23);   // a Friday
        assertEquals("Today", Weather.dayName(today, today, java.util.Locale.ENGLISH));
        assertEquals("Sat", Weather.dayName(today.plusDays(1), today, java.util.Locale.ENGLISH));
    }

    @Test public void rangeBarSitsOnTheWeeksSpan() {
        float[] bar = Weather.rangeBar(20, 25, 18, 28);
        assertEquals(0.2f, bar[0], 1e-6);
        assertEquals(0.7f, bar[1], 1e-6);
        float[] flat = Weather.rangeBar(20, 20, 20, 20);
        assertEquals(0f, flat[0], 0f);
        assertEquals(1f, flat[1], 0f);
    }

    @Test public void barColoursWarmUp() {
        assertEquals(0xFF5AC8FA, Weather.tempColour(8));
        assertEquals(0xFFF5D547, Weather.tempColour(26));
        assertEquals(0xFFFF5E3A, Weather.tempColour(36));
    }
}
