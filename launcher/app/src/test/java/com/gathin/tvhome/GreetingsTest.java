package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Random;

import org.junit.Test;

public class GreetingsTest {
    @Test
    public void partsOfTheDay() {
        assertEquals(Greetings.Slot.LATE_NIGHT, Greetings.slot(2));
        assertEquals(Greetings.Slot.EARLY, Greetings.slot(6));
        assertEquals(Greetings.Slot.MORNING, Greetings.slot(9));
        assertEquals(Greetings.Slot.AFTERNOON, Greetings.slot(14));
        assertEquals(Greetings.Slot.EVENING, Greetings.slot(19));
        assertEquals(Greetings.Slot.NIGHT, Greetings.slot(23));
    }

    @Test
    public void fridayNightAndRainJoinTheMix() {
        List<String> friday = Greetings.candidates(22, DayOfWeek.FRIDAY, Weather.Sky.RAIN);
        assertTrue(friday.contains("Friday night. Finally."));
        assertTrue(friday.contains("Rain outside. Stay in."));
        assertFalse(Greetings.candidates(22, DayOfWeek.TUESDAY, null).contains("Friday night. Finally."));
        assertFalse(Greetings.candidates(9, DayOfWeek.FRIDAY, null).contains("Friday night. Finally."));
    }

    @Test
    public void neverTheSameLineTwiceRunning() {
        Random random = new Random(7);
        String previous = null;
        for (int i = 0; i < 200; i++) {
            String line = Greetings.pick(19, DayOfWeek.WEDNESDAY, Weather.Sky.CLOUDS, previous, random);
            assertNotEquals(previous, line);
            previous = line;
        }
    }

    @Test
    public void everyLineFitsBesideTheWeatherCard() {
        for (DayOfWeek day : DayOfWeek.values()) {
            for (Weather.Sky sky : Weather.Sky.values()) {
                for (int hour = 0; hour < 24; hour++) {
                    for (String line : Greetings.candidates(hour, day, sky)) {
                        assertTrue(line, line.length() <= Greetings.MAX_LENGTH);
                    }
                }
            }
        }
    }
}
