package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps wallpapers/ filled with the Tastemaker gallery (tastemaker_sync). Runs off the main thread, one sync
 * at a time; Home rebuilds on its next resume when {@link #revision} moved.
 */
final class TastemakerSync {
    private TastemakerSync() { }

    private static final String TAG = "TastemakerSync";
    private static final String LIST_URL = "https://vxnyfjdakstaphslpohr.supabase.co/rest/v1/tastemaker_pieces"
            + "?select=id,title,kind,width,height,original_url,created_at&status=eq.live&order=created_at.desc";
    private static final long INTERVAL_MS = 6 * 3600_000L;
    private static final long MIN_FREE_BYTES = 200L * 1024 * 1024;
    private static final int MAX_DOWNLOADS = 10;
    private static final int MAX_FILES = 100;
    private static final String PREFS = "tastemaker";
    private static final String LAST_OK = "last_ok", CAPPED = "capped", REVISION = "revision";

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    /** A sync is due with nothing cached, right after a capped one, or 6 h after the last good one. */
    static boolean due(long nowMs, long lastOkMs, boolean lastCapped, boolean anyCached) {
        return !anyCached || lastCapped || nowMs - lastOkMs >= INTERVAL_MS;
    }

    /**
     * Sync again at the next Home only while the queue is moving: more pictures waiting, room for them, and
     * at least one picture added this time. Deletes alone do not count, since they leave the download queue
     * where it was; with failing downloads or low space the next sync waits the normal 6 h.
     */
    static boolean keepCapped(boolean roomy, boolean diffCapped, boolean madeProgress) {
        return roomy && diffCapped && madeProgress;
    }

    static boolean rebuildNeeded(long seen, long current) {
        return seen != current;
    }

    /** Bumped each time a sync added or deleted a picture (caption-only changes do not count). */
    static long revision(Context ctx) {
        return prefs(ctx).getLong(REVISION, 0);
    }

    /** Starts a sync in the background when one is due; does nothing while one is running. */
    static void maybeRun(Context context, Config config) {
        if (!config.tastemakerSync || !RUNNING.compareAndSet(false, true)) return;
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                File dir = Config.dir(app);
                if (dir != null) sync(app, new File(dir, ThemeFiles.WALLPAPERS));
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "sync failed", e);   // files and last_ok stay as they were
            } finally {
                RUNNING.set(false);
            }
        });
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void sync(Context ctx, File folder) throws Exception {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no wallpapers folder");
        String[] names = folder.list();
        if (names == null) throw new IOException("wallpapers folder unreadable");
        for (String name : names) if (name.endsWith(".part")) new File(folder, name).delete();
        Set<String> cached = TastemakerPieces.cachedIds(names);
        SharedPreferences prefs = prefs(ctx);
        long now = System.currentTimeMillis();
        if (!due(now, prefs.getLong(LAST_OK, 0), prefs.getBoolean(CAPPED, false), !cached.isEmpty())) return;

        boolean roomy = folder.getUsableSpace() >= MIN_FREE_BYTES;
        String key = ctx.getString(R.string.tastemaker_key);
        Map<String, String> headers = new HashMap<>();
        headers.put("apikey", key);
        headers.put("Authorization", "Bearer " + key);
        List<TastemakerPieces.Piece> live = TastemakerPieces.parse(
                new String(Http.get(LIST_URL, headers, 15_000, 512 * 1024), StandardCharsets.UTF_8));
        TastemakerPieces.Diff diff = TastemakerPieces.diff(live, cached, MAX_DOWNLOADS, MAX_FILES);

        boolean added = false, deleted = false;
        if (roomy) {
            // One picture at a time: the writer peaks near 46 MB. A bad picture is skipped and retried next sync.
            for (TastemakerPieces.Piece piece : diff.download) added |= download(ctx, piece, folder);
        }
        for (String id : diff.delete) deleted |= new File(folder, TastemakerPieces.fileName(id)).delete();

        List<TastemakerPieces.Piece> present = new ArrayList<>();
        for (TastemakerPieces.Piece piece : live) {
            if (new File(folder, TastemakerPieces.fileName(piece.id)).isFile()) present.add(piece);
        }
        writeCaptions(folder, TastemakerPieces.captionLines(present));

        SharedPreferences.Editor edit = prefs.edit().putLong(LAST_OK, now)
                .putBoolean(CAPPED, keepCapped(roomy, diff.capped, added));
        if (added || deleted) edit.putLong(REVISION, prefs.getLong(REVISION, 0) + 1);
        edit.apply();
    }

    /** True when tm-<id>.jpg was written; a failure is logged and leaves nothing behind. */
    private static boolean download(Context ctx, TastemakerPieces.Piece piece, File folder) {
        File temp = null;
        try {
            temp = File.createTempFile("tastemaker", ".img", ctx.getCacheDir());
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(Http.get(piece.url, Collections.<String, String>emptyMap(), 60_000, 20 * 1024 * 1024));
            }
            if (TastemakerImage.write(temp, new File(folder, TastemakerPieces.fileName(piece.id)))) return true;
            Log.w(TAG, "could not write piece " + piece.id);
        } catch (Exception | OutOfMemoryError e) {
            Log.w(TAG, "download failed for piece " + piece.id, e);
        } finally {
            if (temp != null) temp.delete();
        }
        return false;
    }

    /** Rewrites captions.txt with {@code lines}, keeping any non-Tastemaker lines a theme put there. */
    private static void writeCaptions(File folder, List<String> lines) throws IOException {
        File file = new File(folder, WallpaperCaptions.FILE_NAME);
        List<String> all = new ArrayList<>();
        if (file.isFile()) {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                if (!line.startsWith("tm-")) all.add(line);
            }
        }
        all.addAll(lines);
        File temp = new File(folder, WallpaperCaptions.FILE_NAME + ".tmp");
        Files.write(temp.toPath(), all, StandardCharsets.UTF_8);
        if (!temp.renameTo(file)) {
            temp.delete();
            throw new IOException("could not replace captions");
        }
    }
}
