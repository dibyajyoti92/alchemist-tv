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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps wallpapers/ filled with the Tastemaker gallery (tastemaker_sync) and a rolling set of Wallhaven pictures
 * (with a key). Runs off the main thread, one sync at a time; Home rebuilds on its next resume when
 * {@link #revision} moved.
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
    private static final String WH_LAST_OK = "wh_last_ok", WN_LAST_OK = "wn_last_ok", SP_LAST_RUN = "sp_last_run";

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final java.util.Random PAGES = new java.util.Random();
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

    /**
     * Starts a sync in the background when one is due; does nothing while one is running. Tastemaker runs with
     * tastemaker_sync on, Wallhaven with a key; each only when the chosen wallpaper source plays it.
     */
    static void maybeRun(Context context, Config config) {
        Context app = context.getApplicationContext();
        String source = WallpaperSources.effective(app);
        boolean tastemaker = config.tastemakerSync && WallpaperSources.wantsTastemaker(source);
        boolean wallhaven = WallpaperSources.wantsWallhaven(source);   // effective() is Tastemaker without a key
        boolean nsfw = wallhaven && WallpaperSources.nsfw(app);
        boolean spotlight = WallpaperSources.spotlightOn(app)
                && (!app.getString(R.string.tmdb_key).isEmpty() || YouTubeSignIn.signedIn(app));
        if (!(tastemaker || wallhaven || spotlight) || !RUNNING.compareAndSet(false, true)) return;
        WORKER.execute(() -> {
            try {
                File dir = Config.dir(app);
                if (dir != null) sync(app, new File(dir, ThemeFiles.WALLPAPERS), tastemaker, wallhaven, nsfw, spotlight);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "sync failed", e);   // files and last_ok stay as they were
            } finally {
                RUNNING.set(false);
            }
        });
    }

    /** Spotlight switched on or the TV just signed in to YouTube: the next sync runs now, whatever the 6 h cadence says. */
    static void runSpotlightNow(Context context, Config config) {
        prefs(context.getApplicationContext()).edit().remove(SP_LAST_RUN).apply();
        maybeRun(context, config);
    }

    /**
     * "Fetch new wallpapers": a fresh Wallhaven batch now, whatever the 6 h cadence says, replacing the oldest
     * pictures beyond the 30 / 70 caps. Runs after any sync in progress; {@code onDone} gets the number of new
     * pictures on the main thread (0 when the fetch failed or there is no key).
     */
    static void fetchWallhavenNow(Context context, java.util.function.IntConsumer onDone) {
        Context app = context.getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        WORKER.execute(() -> {
            int added = 0;
            try {
                File dir = Config.dir(app);
                if (dir != null && !app.getString(R.string.wallhaven_key).isEmpty()) {
                    added = fetchNow(app, new File(dir, ThemeFiles.WALLPAPERS), WallpaperSources.nsfw(app));
                }
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "wallhaven fetch failed", e);
            }
            int count = added;
            main.post(() -> onDone.accept(count));
        });
    }

    private static int fetchNow(Context ctx, File folder, boolean nsfw) throws Exception {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no wallpapers folder");
        String[] before = folder.list();
        if (before == null) throw new IOException("wallpapers folder unreadable");
        Set<String> whBefore = Wallhaven.cachedIds(before), wnBefore = Wallhaven.cachedIds(before, Wallhaven.Kind.NSFW);
        boolean roomy = folder.getUsableSpace() >= MIN_FREE_BYTES;
        long now = System.currentTimeMillis();
        SharedPreferences prefs = prefs(ctx);
        SharedPreferences.Editor edit = prefs.edit();
        boolean changed = false;
        try {
            changed |= syncWallhaven(ctx, folder, Wallhaven.Kind.SFW, whBefore,
                    Wallhaven.fetchNowDownloads(Wallhaven.Kind.SFW, nsfw), WH_LAST_OK, roomy, now, edit);
        } catch (Exception | OutOfMemoryError e) {
            Log.w(TAG, "wallhaven fetch failed", e);
        }
        if (nsfw) {
            try {
                changed |= syncWallhaven(ctx, folder, Wallhaven.Kind.NSFW, wnBefore,
                        Wallhaven.fetchNowDownloads(Wallhaven.Kind.NSFW, true), WN_LAST_OK, roomy, now, edit);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "wallhaven nsfw fetch failed", e);
            }
        }
        String[] after = folder.list();
        if (after == null) throw new IOException("wallpapers folder unreadable");
        Set<String> whAfter = Wallhaven.cachedIds(after), wnAfter = Wallhaven.cachedIds(after, Wallhaven.Kind.NSFW);
        List<String> fresh = new ArrayList<>(Wallhaven.captionLines(whAfter));
        fresh.addAll(Wallhaven.captionLines(wnAfter, Wallhaven.Kind.NSFW));
        writeCaptions(folder, fresh, new HashSet<>(Arrays.asList(after)));
        if (changed) edit.putLong(REVISION, prefs.getLong(REVISION, 0) + 1);
        edit.apply();
        int added = 0;
        for (String id : whAfter) if (!whBefore.contains(id)) added++;
        for (String id : wnAfter) if (!wnBefore.contains(id)) added++;
        return added;
    }

    /**
     * NSFW mode switched off: delete every NSFW picture. Runs on the sync's own worker, so a sync that is still
     * downloading NSFW pictures finishes first and its files go too.
     */
    static void deleteNsfw(Context context) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            File dir = Config.dir(app);
            if (dir == null) return;
            File folder = new File(dir, ThemeFiles.WALLPAPERS);
            for (String name : Wallhaven.nsfwFiles(folder.list())) new File(folder, name).delete();
            prefs(app).edit().remove(WN_LAST_OK).apply();
        });
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * One run for both feeds: Tastemaker, then Wallhaven, then captions.txt once. A feed whose list fails to load
     * or parse changes nothing of its own (no deletes, no last_ok) and leaves the other feed's work standing.
     */
    private static void sync(Context ctx, File folder, boolean tastemaker, boolean wallhaven, boolean nsfw,
                             boolean spotlight) throws Exception {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no wallpapers folder");
        String[] names = folder.list();
        if (names == null) throw new IOException("wallpapers folder unreadable");
        for (String name : names) if (name.endsWith(".part")) new File(folder, name).delete();
        Set<String> tmCached = TastemakerPieces.cachedIds(names);
        Set<String> whCached = Wallhaven.cachedIds(names);
        Set<String> wnCached = Wallhaven.cachedIds(names, Wallhaven.Kind.NSFW);
        SharedPreferences prefs = prefs(ctx);
        long now = System.currentTimeMillis();
        boolean tmDue = tastemaker && due(now, prefs.getLong(LAST_OK, 0), prefs.getBoolean(CAPPED, false),
                !tmCached.isEmpty());
        boolean whDue = wallhaven && Wallhaven.due(now, prefs.getLong(WH_LAST_OK, 0), whCached.size(), INTERVAL_MS);
        boolean wnDue = nsfw && Wallhaven.due(now, prefs.getLong(WN_LAST_OK, 0), wnCached.size(), INTERVAL_MS);
        boolean spDue = spotlight && SpotlightSync.due(now, prefs.getLong(SP_LAST_RUN, 0));
        if (!tmDue && !whDue && !wnDue && !spDue) return;

        boolean roomy = folder.getUsableSpace() >= MIN_FREE_BYTES;
        SharedPreferences.Editor edit = prefs.edit();
        List<String> fresh = new ArrayList<>();
        boolean changed = false;
        if (tmDue) {
            try {
                changed |= syncTastemaker(ctx, folder, tmCached, roomy, now, edit, fresh);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "tastemaker sync failed", e);
            }
        }
        if (whDue) {
            try {
                changed |= syncWallhaven(ctx, folder, Wallhaven.Kind.SFW, whCached,
                        Wallhaven.downloads(Wallhaven.Kind.SFW, nsfw), WH_LAST_OK, roomy, now, edit);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "wallhaven sync failed", e);
            }
        }
        if (wnDue) {
            try {
                changed |= syncWallhaven(ctx, folder, Wallhaven.Kind.NSFW, wnCached,
                        Wallhaven.downloads(Wallhaven.Kind.NSFW, true), WN_LAST_OK, roomy, now, edit);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "wallhaven nsfw sync failed", e);
            }
        }
        if (spDue) {
            try {
                changed |= SpotlightSync.run(ctx, folder, roomy, now);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, "spotlight sync failed", e);
            }
            edit.putLong(SP_LAST_RUN, now);
        }

        String[] after = folder.list();
        if (after == null) throw new IOException("wallpapers folder unreadable");
        fresh.addAll(Wallhaven.captionLines(Wallhaven.cachedIds(after)));
        fresh.addAll(Wallhaven.captionLines(Wallhaven.cachedIds(after, Wallhaven.Kind.NSFW), Wallhaven.Kind.NSFW));
        writeCaptions(folder, fresh, new HashSet<>(Arrays.asList(after)));
        if (changed) edit.putLong(REVISION, prefs.getLong(REVISION, 0) + 1);
        edit.apply();
    }

    /** The Tastemaker gallery: newest 100 landscape pieces; adds their caption lines to {@code captions}. */
    private static boolean syncTastemaker(Context ctx, File folder, Set<String> cached, boolean roomy, long now,
            SharedPreferences.Editor edit, List<String> captions) throws Exception {
        String key = ctx.getString(R.string.tastemaker_key);
        Map<String, String> headers = new HashMap<>();
        headers.put("apikey", key);
        headers.put("Authorization", "Bearer " + key);
        List<TastemakerPieces.Piece> live = TastemakerPieces.parse(
                new String(Http.get(LIST_URL, headers, 15_000, 512 * 1024), StandardCharsets.UTF_8));
        // Pieces banned by two skips are left out: never downloaded again, and a cached one is deleted below.
        Set<String> banned = WallpaperMemory.banned(ctx);
        live = new ArrayList<>(live);
        live.removeIf(piece -> banned.contains(TastemakerPieces.fileName(piece.id)));
        TastemakerPieces.Diff diff = TastemakerPieces.diff(live, cached, MAX_DOWNLOADS, MAX_FILES);

        boolean added = false, deleted = false;
        if (roomy) {
            // One picture at a time: the writer peaks near 46 MB. A bad picture is skipped and retried next sync.
            for (TastemakerPieces.Piece piece : diff.download) {
                added |= download(ctx, piece.url, new File(folder, TastemakerPieces.fileName(piece.id)));
            }
        }
        for (String id : diff.delete) deleted |= new File(folder, TastemakerPieces.fileName(id)).delete();

        List<TastemakerPieces.Piece> present = new ArrayList<>();
        for (TastemakerPieces.Piece piece : live) {
            if (new File(folder, TastemakerPieces.fileName(piece.id)).isFile()) present.add(piece);
        }
        captions.addAll(TastemakerPieces.captionLines(present));
        edit.putLong(LAST_OK, now).putBoolean(CAPPED, keepCapped(roomy, diff.capped, added));
        return added || deleted;
    }

    /**
     * Wallhaven: up to 10 new random pictures, then the oldest wh- files beyond 30 go. The key travels only in
     * the X-API-Key header, never in a URL (Http's errors name the URL) or the log.
     */
    private static boolean syncWallhaven(Context ctx, File folder, Wallhaven.Kind kind, Set<String> cached, int max,
            String lastOkKey, boolean roomy, long now, SharedPreferences.Editor edit) throws Exception {
        Map<String, String> headers = new HashMap<>();
        headers.put("X-API-Key", ctx.getString(R.string.wallhaven_key));
        // Only pictures never had: not cached, never fetched before, never banned.
        Set<String> known = new HashSet<>(cached);
        known.addAll(WallpaperMemory.fetched(ctx));
        for (String name : WallpaperMemory.banned(ctx)) {
            String id = WallpaperMemory.wallhavenId(name);
            if (id != null) known.add(id);
        }
        // The year's toplist first, from a random page; once it has nothing new, all-time favourites.
        SharedPreferences prefs = prefs(ctx);
        List<Wallhaven.Wall> picks = new ArrayList<>();
        for (String sorting : new String[]{Wallhaven.TOPLIST, Wallhaven.FAVORITES}) {
            String pagesKey = "wh_pages_" + kind.name() + (Wallhaven.TOPLIST.equals(sorting) ? "_top" : "_fav");
            int pages = prefs.getInt(pagesKey, 1);
            for (int attempt = 0; attempt < 3 && picks.size() < max; attempt++) {
                String body = new String(Http.get(kind.searchUrl(sorting, 1 + PAGES.nextInt(pages)), headers,
                        15_000, 512 * 1024), StandardCharsets.UTF_8);
                pages = Wallhaven.lastPage(body);
                edit.putInt(pagesKey, pages);
                for (Wallhaven.Wall wall : Wallhaven.toDownload(Wallhaven.parse(body, kind), known, max - picks.size())) {
                    picks.add(wall);
                    known.add(wall.id);
                }
            }
            if (picks.size() >= max) break;
        }
        boolean added = false, deleted = false;
        List<String> fetchedNow = new ArrayList<>();
        if (roomy) {
            for (Wallhaven.Wall wall : picks) {
                if (download(ctx, wall.url, new File(folder, Wallhaven.fileName(kind, wall.id)))) {
                    added = true;
                    fetchedNow.add(wall.id);
                }
            }
        }
        WallpaperMemory.addFetched(ctx, fetchedNow);
        String[] names = folder.list();
        if (names == null) throw new IOException("wallpapers folder unreadable");
        Map<String, Long> modified = new HashMap<>();
        for (String id : Wallhaven.cachedIds(names, kind)) {
            String name = Wallhaven.fileName(kind, id);
            modified.put(name, new File(folder, name).lastModified());
        }
        for (String name : Wallhaven.evict(modified, WallpaperMemory.seen(ctx), kind.maxFiles)) {
            deleted |= new File(folder, name).delete();
        }
        edit.putLong(lastOkKey, now);
        return added || deleted;
    }

    /** True when {@code target} was written from {@code url}; a failure is logged and leaves nothing behind. */
    static boolean download(Context ctx, String url, File target) {
        File temp = null;
        try {
            temp = File.createTempFile("wallpaper", ".img", ctx.getCacheDir());
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(Http.get(url, Collections.<String, String>emptyMap(), 60_000, 20 * 1024 * 1024));
            }
            if (TastemakerImage.write(temp, target)) return true;
            Log.w(TAG, "could not write " + target.getName());
        } catch (Exception | OutOfMemoryError e) {
            Log.w(TAG, "download failed for " + target.getName(), e);
        } finally {
            if (temp != null) temp.delete();
        }
        return false;
    }

    /** Rewrites captions.txt through {@link WallpaperCaptions#merge}, keeping the lines a theme put there. */
    private static void writeCaptions(File folder, List<String> fresh, Set<String> present) throws IOException {
        File file = new File(folder, WallpaperCaptions.FILE_NAME);
        List<String> existing = file.isFile()
                ? Files.readAllLines(file.toPath(), StandardCharsets.UTF_8) : Collections.<String>emptyList();
        List<String> all = WallpaperCaptions.merge(existing, fresh, present);
        File temp = new File(folder, WallpaperCaptions.FILE_NAME + ".tmp");
        Files.write(temp.toPath(), all, StandardCharsets.UTF_8);
        if (!temp.renameTo(file)) {
            temp.delete();
            throw new IOException("could not replace captions");
        }
    }
}
