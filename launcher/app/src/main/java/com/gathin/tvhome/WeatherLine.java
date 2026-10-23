package com.gathin.tvhome;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * weather_line: the weather card under the Alchemist header's clock (an animated sky icon, the temperature and
 * "Partly cloudy · Bengaluru"), from Open-Meteo, refreshed every 30 minutes while Home is visible. The card stays
 * hidden until the first good reading; a failed fetch keeps the last one, and after 3 hours without a good one the
 * card is hidden again. Readings are kept in memory only, so a fresh process fetches on its first start().
 */
final class WeatherLine {
    private static final String TAG = "WeatherLine";
    private static final long REFRESH_MS = 30 * 60_000L;
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_BYTES = 64 * 1024;

    private final View container;
    private final WeatherIconView icon;
    private final TextView temp;
    private final TextView condition;
    private final String place;
    /** Animations on and reduced motion off: the icon moves; otherwise it is a still frame. */
    private final boolean motion;
    private final String url;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Runnable tick = this::refresh;

    private boolean running;
    private boolean fetching;
    private Weather.Reading last;
    private long lastReadingMs;   // SystemClock.elapsedRealtime of the last good reading

    WeatherLine(View container, WeatherIconView icon, TextView temp, TextView condition, String place,
                String lat, String lon, boolean motion) {
        this.container = container;
        this.icon = icon;
        this.temp = temp;
        this.condition = condition;
        this.place = place;
        this.motion = motion;
        this.url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code";
    }

    void start() {
        running = true;
        icon.setAnimating(motion);
        handler.removeCallbacks(tick);
        long age = SystemClock.elapsedRealtime() - lastReadingMs;
        if (last != null && Weather.stale(SystemClock.elapsedRealtime(), lastReadingMs)) container.setVisibility(View.GONE);
        if (last == null || age >= REFRESH_MS) refresh();
        else handler.postDelayed(tick, REFRESH_MS - age);
    }

    void stop() {
        running = false;
        icon.setAnimating(false);
        handler.removeCallbacks(tick);
    }

    /** Ends the network thread; the Home activity is going away. */
    void close() {
        stop();
        net.shutdownNow();
    }

    private void refresh() {
        handler.removeCallbacks(tick);
        if (!running) return;
        handler.postDelayed(tick, REFRESH_MS);
        if (fetching) return;
        fetching = true;
        net.execute(() -> {
            Weather.Reading r = null;
            try {
                byte[] body = Http.get(url, Collections.<String, String>emptyMap(), TIMEOUT_MS, MAX_BYTES);
                r = Weather.parse(new String(body, StandardCharsets.UTF_8));
                if (r == null) Log.w(TAG, "No temperature in the answer");
            } catch (Exception e) {
                Log.w(TAG, "Weather fetch failed: " + e);
            }
            Weather.Reading result = r;
            handler.post(() -> onResult(result));
        });
    }

    private void onResult(Weather.Reading r) {
        fetching = false;
        if (!running) return;   // Home went to the background while the request was out
        long now = SystemClock.elapsedRealtime();
        if (r != null) {
            last = r;
            lastReadingMs = now;
            temp.setText(Weather.label(r.temperature));
            icon.setSky(Weather.sky(r.code));
            condition.setText(container.getResources().getString(nameOf(r.code)) + " \u00B7 " + place);
            container.setVisibility(View.VISIBLE);
        } else if (last != null && Weather.stale(now, lastReadingMs)) {
            container.setVisibility(View.GONE);
        }
    }

    private static int nameOf(int wmoCode) {
        if (wmoCode == 2) return R.string.weather_partly_cloudy;
        switch (Weather.sky(wmoCode)) {
            case CLEAR: return R.string.weather_clear;
            case FOG: return R.string.weather_fog;
            case RAIN: return R.string.weather_rain;
            case STORM: return R.string.weather_storm;
            default: return R.string.weather_clouds;
        }
    }
}
