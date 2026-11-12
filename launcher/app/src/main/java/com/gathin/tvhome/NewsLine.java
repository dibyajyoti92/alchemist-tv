package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The news behind Home's rotating headline (Alchemist fork), refreshed every 30 minutes while Home runs: a Google News
 * round from the TV (NewsSync), then the Worker's /news. The last good reply is kept in news.json, so news shows at once
 * after a reboot and stays while the Worker can't be reached.
 */
final class NewsLine {
    interface Listener {
        void onStories(List<NewsFeed.Story> rotation);
    }

    static final String CACHE = "news.json";
    private static final String TAG = "TvHome.News", PREFS = "news", SENT = "sent";
    private static final long REFRESH_MS = 30 * 60_000L;
    private static final int TIMEOUT_MS = 15_000, MAX_BYTES = 512 * 1024, SENT_KEEP = 400;

    private final Context ctx;
    private final String base, token;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private List<NewsFeed.Story> stories = Collections.emptyList();
    private boolean running, fetching;
    private long lastMs;

    private final Runnable tick = this::refresh;

    NewsLine(Context ctx, String baseUrl, String token, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.base = baseUrl.replaceAll("/+$", "");
        this.token = token;
        this.listener = listener;
        stories = NewsFeed.rotation(NewsFeed.parse(read(cache(this.ctx))));
    }

    static File cache(Context ctx) {
        return new File(ctx.getFilesDir(), CACHE);
    }

    List<NewsFeed.Story> stories() {
        return stories;
    }

    void start() {
        running = true;
        if (!stories.isEmpty()) listener.onStories(stories);
        long age = SystemClock.elapsedRealtime() - lastMs;
        main.removeCallbacks(tick);
        if (lastMs == 0 || age >= REFRESH_MS) refresh();
        else main.postDelayed(tick, REFRESH_MS - age);
    }

    void stop() {
        running = false;
        main.removeCallbacks(tick);
    }

    void close() {
        stop();
        net.shutdownNow();
    }

    private void refresh() {
        main.removeCallbacks(tick);
        if (!running) return;
        main.postDelayed(tick, REFRESH_MS);
        if (fetching) return;
        fetching = true;
        lastMs = SystemClock.elapsedRealtime();
        net.execute(() -> {
            String reply = null;
            try {
                SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                Set<String> known = new HashSet<>(prefs.getStringSet(SENT, Collections.<String>emptySet()));
                for (NewsFeed.Story s : stories) known.add(s.id);
                List<String> sent = NewsSync.round(base, token, known);
                if (!sent.isEmpty()) remember(prefs, sent);
                reply = new String(Http.get(base + "/news", Collections.singletonMap("Authorization", "Bearer " + token),
                        TIMEOUT_MS, MAX_BYTES), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "news: " + e.getMessage());
            }
            List<NewsFeed.Story> fresh = reply == null ? null : NewsFeed.parse(reply);
            if (fresh != null && !fresh.isEmpty()) write(cache(ctx), reply);
            main.post(() -> {
                fetching = false;
                if (fresh == null || fresh.isEmpty()) return;   // keep what's on screen
                stories = NewsFeed.rotation(fresh);
                if (running) listener.onStories(stories);
            });
        });
    }

    /**
     * The ids sent to the Worker, so a story isn't decoded and sent twice. shortcut: a string set has no order, so past
     * 400 the trim can drop a recent id; that costs one re-send the Worker ignores (INSERT OR IGNORE).
     */
    private static void remember(SharedPreferences prefs, List<String> sent) {
        List<String> all = new ArrayList<>(new LinkedHashSet<>(prefs.getStringSet(SENT, Collections.<String>emptySet())));
        all.addAll(sent);
        if (all.size() > SENT_KEEP) all = all.subList(all.size() - SENT_KEEP, all.size());
        prefs.edit().putStringSet(SENT, new HashSet<>(all)).apply();
    }

    private static String read(File f) {
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void write(File f, String text) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) tmp.delete();
    }
}
