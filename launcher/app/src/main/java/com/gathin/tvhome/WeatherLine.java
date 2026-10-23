package com.gathin.tvhome;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * weather_line: the current temperature and a sky icon in the Alchemist header, from Open-Meteo, refreshed every
 * 30 minutes while Home is visible. A failed fetch keeps the last reading; after 3 hours without a good one the
 * container is hidden. Readings are kept in memory only, so a fresh process fetches on its first start().
 */
final class WeatherLine {
    private static final String TAG = "WeatherLine";
    private static final long REFRESH_MS = 30 * 60_000L;
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_BYTES = 64 * 1024;

    private final View container;
    private final ImageView icon;
    private final TextView temp;
    private final String url;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Runnable tick = this::refresh;

    private boolean running;
    private boolean fetching;
    private Weather.Reading last;
    private long lastReadingMs;   // SystemClock.elapsedRealtime of the last good reading

    WeatherLine(View container, ImageView icon, TextView temp, String lat, String lon) {
        this.container = container;
        this.icon = icon;
        this.temp = temp;
        this.url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code";
    }

    void start() {
        running = true;
        handler.removeCallbacks(tick);
        long age = SystemClock.elapsedRealtime() - lastReadingMs;
        if (last != null && Weather.stale(SystemClock.elapsedRealtime(), lastReadingMs)) container.setVisibility(View.GONE);
        if (last == null || age >= REFRESH_MS) refresh();
        else handler.postDelayed(tick, REFRESH_MS - age);
    }

    void stop() {
        running = false;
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
            Weather.Sky sky = Weather.sky(r.code);
            icon.setImageResource(iconOf(sky));
            icon.setContentDescription(container.getResources().getString(nameOf(sky)));
            container.setVisibility(View.VISIBLE);
        } else if (last != null && Weather.stale(now, lastReadingMs)) {
            container.setVisibility(View.GONE);
        }
    }

    private static int iconOf(Weather.Sky sky) {
        switch (sky) {
            case CLEAR: return R.drawable.ic_wx_clear;
            case FOG: return R.drawable.ic_wx_fog;
            case RAIN: return R.drawable.ic_wx_rain;
            case STORM: return R.drawable.ic_wx_storm;
            default: return R.drawable.ic_wx_cloud;
        }
    }

    private static int nameOf(Weather.Sky sky) {
        switch (sky) {
            case CLEAR: return R.string.weather_clear;
            case FOG: return R.string.weather_fog;
            case RAIN: return R.string.weather_rain;
            case STORM: return R.string.weather_storm;
            default: return R.string.weather_clouds;
        }
    }
}
