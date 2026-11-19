package com.gathin.tvhome;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * weather_line: the iOS-style weather card under the Alchemist header's clock: the place, temperature, an animated
 * sky (the moon on clear nights), condition, today's high and low, feels-like, humidity and wind, then the week
 * with an animated icon, rain chance and a low-to-high bar per day. From Open-Meteo, refreshed every 30 minutes
 * while Home is visible. The card stays
 * hidden until the first good reading; a failed fetch keeps the last one, and after 3 hours without a good one the
 * card is hidden again. Readings are kept in memory only, so a fresh process fetches on its first start().
 */
final class WeatherLine {
    private static final String TAG = "WeatherLine";
    private static final long REFRESH_MS = 30 * 60_000L;
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_BYTES = 64 * 1024;

    private static final long ROW_FRAME_MS = 66;   // the week's small icons at ~15 fps
    private static final int RAIN_SHOWN_PCT = 20;

    private final View container;
    private final WeatherIconView icon;
    private final TextView temp, condition, highLow, details;
    private final ViewGroup days;
    /** The expanded part: details and the week. */
    private final View more;
    private View barItem;
    private WeatherIconView barIcon;
    private TextView barTemp;
    private boolean open;
    private boolean expanded;
    private final List<WeatherIconView> rowIcons = new ArrayList<>();
    /** Animations on and reduced motion off: the icon moves; otherwise it is a still frame. */
    private final boolean motion;
    private final String url;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Runnable tick = this::refresh;

    private boolean running;
    private boolean fetching;
    private Weather.Forecast last;
    private long lastReadingMs;   // SystemClock.elapsedRealtime of the last good reading

    WeatherLine(View card, String place, String lat, String lon, boolean motion) {
        this.container = card;
        this.icon = card.findViewById(R.id.weatherIcon);
        this.temp = card.findViewById(R.id.weatherTemp);
        this.condition = card.findViewById(R.id.weatherCondition);
        this.highLow = card.findViewById(R.id.weatherHighLow);
        this.details = card.findViewById(R.id.weatherDetails);
        this.days = card.findViewById(R.id.weatherDays);
        this.more = card.findViewById(R.id.weatherMore);
        ((TextView) card.findViewById(R.id.weatherPlace)).setText(place);
        this.motion = motion;
        this.url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code,apparent_temperature,relative_humidity_2m,wind_speed_10m,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=7";
    }

    boolean expanded() {
        return expanded;
    }

    /**
     * alchemist_header's weather item: from now on the item shows the temperature and icon, and the card stays hidden
     * until {@link #setOpen} opens it under the item.
     */
    void attachBarItem(View item) {
        barItem = item;
        barIcon = item.findViewById(R.id.navWeatherIcon);
        barTemp = item.findViewById(R.id.navWeatherTemp);
        container.setFocusable(false);
        container.setClickable(false);
        if (last != null) bindBar(last);
        showFresh(last != null && !Weather.stale(SystemClock.elapsedRealtime(), lastReadingMs));
    }

    boolean isOpen() {
        return open;
    }

    /** Opens the card, expanded, under the bar item; or closes it. */
    void setOpen(boolean on) {
        open = on && barItem != null && barItem.getVisibility() == View.VISIBLE;
        setExpanded(open);
        container.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    /** A fresh reading shows the weather; a stale one hides it (the bar item, or the card without one). */
    private void showFresh(boolean fresh) {
        if (barItem == null) {
            container.setVisibility(fresh ? View.VISIBLE : View.GONE);
            return;
        }
        barItem.setVisibility(fresh ? View.VISIBLE : View.GONE);
        if (!fresh) setOpen(false);
        else container.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    private void bindBar(Weather.Forecast f) {
        if (barTemp == null) return;
        barTemp.setText(Weather.label(f.now.temperature));
        barIcon.setSky(Weather.sky(f.now.code));
        barIcon.setNight(!f.day);
    }

    /** Opens or closes the details and the week under the compact card. */
    void setExpanded(boolean on) {
        if (expanded == on) return;
        expanded = on;
        more.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            more.setAlpha(0f);
            more.animate().alpha(1f).setDuration(motion ? 180 : 0).start();
        }
        for (WeatherIconView row : rowIcons) row.setAnimating(on && motion && running);
    }

    /** The sky now, for the greeting; null before the first reading. */
    Weather.Sky sky() {
        return last == null ? null : Weather.sky(last.now.code);
    }

    void start() {
        running = true;
        animate(motion);
        handler.removeCallbacks(tick);
        long age = SystemClock.elapsedRealtime() - lastReadingMs;
        if (last != null && Weather.stale(SystemClock.elapsedRealtime(), lastReadingMs)) showFresh(false);
        if (last == null || age >= REFRESH_MS) refresh();
        else handler.postDelayed(tick, REFRESH_MS - age);
    }

    void stop() {
        running = false;
        animate(false);
        handler.removeCallbacks(tick);
    }

    /** Ends the network thread; the Home activity is going away. */
    void close() {
        stop();
        net.shutdownNow();
    }

    private void animate(boolean on) {
        icon.setAnimating(on);
        // The top bar's icon stays still: its loop redrew Home ~30 times a second for a 18 dp icon. The open card animates.
        for (WeatherIconView row : rowIcons) row.setAnimating(on && expanded);   // hidden rows stay still
    }

    private void refresh() {
        handler.removeCallbacks(tick);
        if (!running) return;
        handler.postDelayed(tick, REFRESH_MS);
        if (fetching) return;
        fetching = true;
        net.execute(() -> {
            Weather.Forecast r = null;
            try {
                byte[] body = Http.get(url, Collections.<String, String>emptyMap(), TIMEOUT_MS, MAX_BYTES);
                r = Weather.parseForecast(new String(body, StandardCharsets.UTF_8));
                if (r == null) Log.w(TAG, "No temperature in the answer");
            } catch (Exception e) {
                Log.w(TAG, "Weather fetch failed: " + e);
            }
            Weather.Forecast result = r;
            handler.post(() -> onResult(result));
        });
    }

    private void onResult(Weather.Forecast r) {
        fetching = false;
        if (!running) return;   // Home went to the background while the request was out
        long now = SystemClock.elapsedRealtime();
        if (r != null) {
            last = r;
            lastReadingMs = now;
            bind(r);
            showFresh(true);
        } else if (last != null && Weather.stale(now, lastReadingMs)) {
            showFresh(false);
        }
    }

    private void bind(Weather.Forecast f) {
        bindBar(f);
        temp.setText(Weather.label(f.now.temperature));
        icon.setSky(Weather.sky(f.now.code));
        icon.setNight(!f.day);
        condition.setText(nameOf(f.now.code));
        Weather.Day today = f.days.isEmpty() ? null : f.days.get(0);
        highLow.setText(today == null ? "" : "H:" + Weather.label(today.max) + "  L:" + Weather.label(today.min));
        List<String> parts = new ArrayList<>();
        if (!Double.isNaN(f.feels)) parts.add("Feels " + Weather.label(f.feels));
        if (f.humidity >= 0) parts.add("Humidity " + f.humidity + "%");
        if (!Double.isNaN(f.wind)) parts.add("Wind " + Math.round(f.wind) + " km/h");
        details.setText(android.text.TextUtils.join("  \u00B7  ", parts));
        details.setVisibility(parts.isEmpty() ? View.GONE : View.VISIBLE);

        double weekMin = Double.MAX_VALUE, weekMax = -Double.MAX_VALUE;
        for (Weather.Day d : f.days) {
            weekMin = Math.min(weekMin, d.min);
            weekMax = Math.max(weekMax, d.max);
        }
        LayoutInflater inflater = LayoutInflater.from(container.getContext());
        while (days.getChildCount() < f.days.size()) {
            View row = inflater.inflate(R.layout.item_weather_day, days, false);
            WeatherIconView rowIcon = row.findViewById(R.id.icon);
            rowIcon.setFrameMs(ROW_FRAME_MS);
            rowIcon.setAnimating(motion && running && expanded);
            rowIcons.add(rowIcon);
            days.addView(row);
        }
        LocalDate todayDate = LocalDate.now();
        Locale locale = container.getResources().getConfiguration().getLocales().get(0);
        for (int i = 0; i < days.getChildCount(); i++) {
            View row = days.getChildAt(i);
            if (i >= f.days.size()) {
                row.setVisibility(View.GONE);
                continue;
            }
            Weather.Day d = f.days.get(i);
            row.setVisibility(View.VISIBLE);
            ((TextView) row.findViewById(R.id.day)).setText(Weather.dayName(d.date, todayDate, locale));
            ((WeatherIconView) row.findViewById(R.id.icon)).setSky(Weather.sky(d.code));
            ((TextView) row.findViewById(R.id.rain)).setText(d.rainPct >= RAIN_SHOWN_PCT ? d.rainPct + "%" : "");
            ((TextView) row.findViewById(R.id.low)).setText(Weather.label(d.min));
            ((TextView) row.findViewById(R.id.high)).setText(Weather.label(d.max));
            float[] bar = Weather.rangeBar(d.min, d.max, weekMin, weekMax);
            ((RangeBarView) row.findViewById(R.id.bar)).setRange(bar[0], bar[1],
                    Weather.tempColour(d.min), Weather.tempColour(d.max));
            row.setContentDescription(Weather.dayName(d.date, todayDate, locale) + ", "
                    + container.getResources().getString(nameOf(d.code)) + ", low " + Weather.label(d.min)
                    + ", high " + Weather.label(d.max));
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
