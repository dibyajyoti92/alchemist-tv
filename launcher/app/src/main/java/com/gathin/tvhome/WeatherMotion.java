package com.gathin.tvhome;

/** weather_line: where the weather card's animated icon is at a moment of its loop. Pure Java. */
final class WeatherMotion {
    private WeatherMotion() {}

    /** The sun's rays, in degrees: one turn every 24 s. */
    static float sunAngle(long ms) {
        return Math.floorMod(ms, 24_000L) * 360f / 24_000f;
    }

    /** A cloud's sideways sway in dp: a sine from -2 to +2 every 6 s. */
    static float cloudDrift(long ms) {
        return (float) (2 * Math.sin(2 * Math.PI * Math.floorMod(ms, 6_000L) / 6_000.0));
    }

    /** Drop i of n, from 0 (top) to just under 1 (bottom): one fall every 900 ms, each drop i/n ahead of drop 0. */
    static float rainDropY(long ms, int i, int n) {
        float y = Math.floorMod(ms, 900L) / 900f + (float) i / n;
        return y >= 1f ? y - 1f : y;
    }

    /** A double flash, 0-80 ms and 160-240 ms, at the start of every 4 s. */
    static boolean lightningOn(long ms) {
        long t = Math.floorMod(ms, 4_000L);
        return t < 80 || (t >= 160 && t < 240);
    }
}
