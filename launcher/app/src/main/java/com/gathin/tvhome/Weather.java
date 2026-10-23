package com.gathin.tvhome;

import org.json.JSONException;
import org.json.JSONObject;

/** Open-Meteo's current reading for the Alchemist header: parsing, the sky it shows and its label. Pure Java. */
final class Weather {
    private Weather() {}

    enum Sky { CLEAR, CLOUDS, FOG, RAIN, STORM }

    static final class Reading {
        final double temperature;
        final int code;

        Reading(double temperature, int code) {
            this.temperature = temperature;
            this.code = code;
        }
    }

    /** How long a reading may stay on the header without a fresh one. */
    static final long STALE_MS = 3 * 3600_000L;

    /** WMO weather code to the icon family; codes the icons do not cover (snow and the like) read as clouds. */
    static Sky sky(int wmoCode) {
        if (wmoCode == 0 || wmoCode == 1) return Sky.CLEAR;
        if (wmoCode == 45 || wmoCode == 48) return Sky.FOG;
        if ((wmoCode >= 51 && wmoCode <= 67) || (wmoCode >= 80 && wmoCode <= 82)) return Sky.RAIN;
        if (wmoCode >= 95 && wmoCode <= 99) return Sky.STORM;
        return Sky.CLOUDS;
    }

    /** current.temperature_2m and current.weather_code, or null when either is missing, null or not a number. */
    static Reading parse(String json) {
        try {
            JSONObject cur = new JSONObject(json).optJSONObject("current");
            if (cur == null || !cur.has("temperature_2m") || cur.isNull("temperature_2m")
                    || !cur.has("weather_code") || cur.isNull("weather_code")) return null;
            return new Reading(cur.getDouble("temperature_2m"), cur.getInt("weather_code"));
        } catch (JSONException e) {
            return null;
        }
    }

    /** The temperature rounded to a whole degree, e.g. "27°"; a small negative rounds to "0°", not "-0°". */
    static String label(double celsius) {
        return Math.round(celsius) + "°";   // Math.round returns a long, so there is no negative zero
    }

    static boolean stale(long nowMs, long readingMs) {
        return nowMs - readingMs >= STALE_MS;
    }
}
