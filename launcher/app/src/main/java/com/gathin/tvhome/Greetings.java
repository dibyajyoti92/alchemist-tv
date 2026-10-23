package com.gathin.tvhome;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * hero_greetings (Alchemist fork): the hero's line, new each time Home comes back, picked for the part of the day,
 * the day of the week and the sky outside, never the same line twice running. No Android types, so it is tested
 * on the JVM. Lines stay short (at most 24 characters) so they fit beside the weather card at 38 sp.
 */
final class Greetings {
    enum Slot { LATE_NIGHT, EARLY, MORNING, AFTERNOON, EVENING, NIGHT }

    static final int MAX_LENGTH = 24;

    private static final List<String> LATE_NIGHT = Arrays.asList(
            "Still up, night owl?", "The quiet hours.", "One more episode?", "Late one tonight.",
            "Midnight snack run?", "Hello, insomniac.");
    private static final List<String> EARLY = Arrays.asList(
            "Up with the sun.", "Early start today.", "Morning, early bird.", "Coffee first.", "Fresh start.");
    private static final List<String> MORNING = Arrays.asList(
            "Good morning.", "Morning, sunshine.", "Coffee and a show?", "Bright and early.", "Hello, morning.");
    private static final List<String> AFTERNOON = Arrays.asList(
            "Good afternoon.", "Afternoon break?", "Hey, welcome back.", "Lunch and a show?", "Taking five?");
    private static final List<String> EVENING = Arrays.asList(
            "Good evening.", "Evening, welcome back.", "Time to unwind.", "Golden hour.", "Kick back a little.");
    private static final List<String> NIGHT = Arrays.asList(
            "Good night.", "Settle in.", "Movie night?", "Lights low, volume up.", "Cozy night in.");

    private Greetings() { }

    static Slot slot(int hour) {
        if (hour < 5) return Slot.LATE_NIGHT;
        if (hour < 8) return Slot.EARLY;
        if (hour < 12) return Slot.MORNING;
        if (hour < 17) return Slot.AFTERNOON;
        if (hour < 21) return Slot.EVENING;
        return Slot.NIGHT;
    }

    /** Everything that suits now: the slot's lines, then the day's and the weather's, which count twice. */
    static List<String> candidates(int hour, DayOfWeek day, Weather.Sky sky) {
        Slot slot = slot(hour);
        List<String> out = new ArrayList<>(pool(slot));
        List<String> special = new ArrayList<>();
        boolean evening = slot == Slot.EVENING || slot == Slot.NIGHT;
        if (day == DayOfWeek.FRIDAY && evening) special.addAll(Arrays.asList("Friday night. Finally.", "Weekend starts now."));
        if (day == DayOfWeek.SATURDAY && !evening) special.add("Slow Saturday?");
        if (day == DayOfWeek.SUNDAY && slot != Slot.LATE_NIGHT) special.addAll(Arrays.asList("Lazy Sunday.", "Sunday reset."));
        if (day == DayOfWeek.MONDAY && (slot == Slot.EARLY || slot == Slot.MORNING)) special.add("Monday again, huh.");
        if (sky == Weather.Sky.RAIN) special.addAll(Arrays.asList("Rain outside. Stay in.", "Perfect rainy-day watch."));
        if (sky == Weather.Sky.STORM) special.add("Stormy out there.");
        if (sky == Weather.Sky.FOG) special.add("Misty out there.");
        if (sky == Weather.Sky.CLEAR && evening) special.add("Clear skies tonight.");
        out.addAll(special);
        out.addAll(special);
        return out;
    }

    /** A line for now, not {@code previous} when there is any other choice. */
    static String pick(int hour, DayOfWeek day, Weather.Sky sky, String previous, Random random) {
        List<String> all = candidates(hour, day, sky), fresh = new ArrayList<>();
        for (String line : all) if (!line.equals(previous)) fresh.add(line);
        List<String> from = fresh.isEmpty() ? all : fresh;
        return from.get(random.nextInt(from.size()));
    }

    private static List<String> pool(Slot slot) {
        switch (slot) {
            case LATE_NIGHT: return LATE_NIGHT;
            case EARLY: return EARLY;
            case MORNING: return MORNING;
            case AFTERNOON: return AFTERNOON;
            case EVENING: return EVENING;
            default: return NIGHT;
        }
    }
}
