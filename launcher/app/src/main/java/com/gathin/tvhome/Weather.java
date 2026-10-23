package com.gathin.tvhome;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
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

    /** One day of the week's forecast. */
    static final class Day {
        final LocalDate date;
        final int code, rainPct;
        final double max, min;

        Day(LocalDate date, int code, double max, double min, int rainPct) {
            this.date = date;
            this.code = code;
            this.max = max;
            this.min = min;
            this.rainPct = rainPct;
        }
    }

    /** The iOS-style card: now, its details, and up to 7 days starting with today. */
    static final class Forecast {
        final Reading now;
        final double feels, wind;
        final int humidity;
        final boolean day;
        final List<Day> days;

        Forecast(Reading now, double feels, int humidity, double wind, boolean day, List<Day> days) {
            this.now = now;
            this.feels = feels;
            this.humidity = humidity;
            this.wind = wind;
            this.day = day;
            this.days = days;
        }
    }

    /**
     * The card's answer: current (temperature, weather code, feels-like, humidity, wind, is_day) and daily
     * (weather code, max, min, rain chance). Null without a current temperature and code; a day with a missing
     * field is left out; missing details read as NaN (or day time), and the card leaves them out.
     */
    static Forecast parseForecast(String json) {
        Reading now = parse(json);
        if (now == null) return null;
        try {
            JSONObject root = new JSONObject(json), cur = root.getJSONObject("current");
            double feels = number(cur, "apparent_temperature"), wind = number(cur, "wind_speed_10m");
            double humidity = number(cur, "relative_humidity_2m");
            boolean day = !cur.has("is_day") || cur.isNull("is_day") || cur.optInt("is_day", 1) != 0;
            List<Day> days = new ArrayList<>();
            JSONObject daily = root.optJSONObject("daily");
            if (daily != null) {
                JSONArray time = daily.optJSONArray("time"), code = daily.optJSONArray("weather_code"),
                        max = daily.optJSONArray("temperature_2m_max"), min = daily.optJSONArray("temperature_2m_min"),
                        rain = daily.optJSONArray("precipitation_probability_max");
                int n = time == null ? 0 : Math.min(7, time.length());
                for (int i = 0; i < n; i++) {
                    if (time.isNull(i) || code == null || code.isNull(i) || max == null || max.isNull(i)
                            || min == null || min.isNull(i)) continue;
                    int pct = rain == null || rain.isNull(i) ? 0 : rain.getInt(i);
                    days.add(new Day(LocalDate.parse(time.getString(i)), code.getInt(i), max.getDouble(i),
                            min.getDouble(i), pct));
                }
            }
            return new Forecast(now, feels, Double.isNaN(humidity) ? -1 : (int) Math.round(humidity), wind, day,
                    Collections.unmodifiableList(days));
        } catch (JSONException | RuntimeException e) {
            return new Forecast(now, Double.NaN, -1, Double.NaN, true, Collections.<Day>emptyList());
        }
    }

    private static double number(JSONObject o, String key) {
        return !o.has(key) || o.isNull(key) ? Double.NaN : o.optDouble(key, Double.NaN);
    }

    /** "Today" for today's date, else the short day name ("Sat"). */
    static String dayName(LocalDate date, LocalDate today, Locale locale) {
        return date.equals(today) ? "Today" : date.getDayOfWeek().getDisplayName(TextStyle.SHORT, locale);
    }

    /** Where a day's low-to-high bar sits on the week's range, as {start, end} fractions of the track. */
    static float[] rangeBar(double min, double max, double weekMin, double weekMax) {
        double span = weekMax - weekMin;
        if (span <= 0) return new float[]{0f, 1f};
        float start = (float) ((min - weekMin) / span), end = (float) ((max - weekMin) / span);
        start = Math.max(0f, Math.min(1f, start));
        end = Math.max(start, Math.min(1f, end));
        return new float[]{start, end};
    }

    /** The bar's colour for a temperature, as iOS shades it: blue when cool through green and yellow to red. */
    static int tempColour(double c) {
        if (c < 12) return 0xFF5AC8FA;
        if (c < 18) return 0xFF4CD9C0;
        if (c < 23) return 0xFF8BD66B;
        if (c < 28) return 0xFFF5D547;
        if (c < 33) return 0xFFFF9F3A;
        return 0xFFFF5E3A;
    }

    /** The temperature rounded to a whole degree, e.g. "27°"; a small negative rounds to "0°", not "-0°". */
    static String label(double celsius) {
        return Math.round(celsius) + "°";   // Math.round returns a long, so there is no negative zero
    }

    static boolean stale(long nowMs, long readingMs) {
        return nowMs - readingMs >= STALE_MS;
    }
}
