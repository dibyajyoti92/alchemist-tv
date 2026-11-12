package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * What the wallpaper rotation remembers (Alchemist fork), so fast cycling keeps meeting new pictures:
 * <ul>
 * <li>seen: every picture plays once before any repeats (a shuffled deck that survives restarts);</li>
 * <li>skips: the refresh button pressed within a minute of a picture appearing; two skips ban it for good (a
 *     Wallhaven picture is deleted and never fetched again, a Tastemaker piece is hidden and dropped);</li>
 * <li>fetched: the last 3,000 Wallhaven ids ever downloaded, so new fetches only bring pictures never had.</li>
 * </ul>
 * The rules are static and pure, tested on the JVM; the store is SharedPreferences plus one small text file.
 */
final class WallpaperMemory {
    static final int SKIPS_TO_BAN = 2;
    static final long SKIP_WINDOW_MS = 60_000;
    static final int FETCHED_KEEP = 3000;
    private static final String PREFS = "wallpaper_memory", SEEN = "seen", SKIPS = "skips", BANNED = "banned";
    private static final String FETCHED_FILE = "wallhaven_fetched.txt";

    private WallpaperMemory() { }

    // ---- pure rules -------------------------------------------------------------------------------------------

    /** The pictures not played yet in this round, never {@code current}; empty means the round is over. */
    static List<String> unseen(List<String> names, Set<String> seen, String current) {
        List<String> out = new ArrayList<>();
        for (String name : names) if (!seen.contains(name) && !name.equals(current)) out.add(name);
        return out;
    }

    /**
     * The next picture: an unseen one at random; when all have been seen, a new round starts ({@code seen} is
     * cleared, the current picture stays out). Null when there is nothing else to show.
     */
    static String next(List<String> names, Set<String> seen, String current, Random random) {
        List<String> pool = unseen(names, seen, current);
        if (pool.isEmpty()) {
            seen.clear();
            pool = unseen(names, seen, current);
        }
        return pool.isEmpty() ? null : pool.get(random.nextInt(pool.size()));
    }

    /** Counts a skip of {@code name}; true when it has now been skipped often enough to be banned. */
    static boolean skip(Map<String, Integer> skips, String name) {
        int count = skips.getOrDefault(name, 0) + 1;
        skips.put(name, count);
        return count >= SKIPS_TO_BAN;
    }

    /**
     * Only Wallhaven pictures can be banned: its supply is endless, while Tastemaker's curated gallery is small enough
     * that quick cycling once banned all of it and the sync deleted every piece.
     */
    static boolean bannable(String name) {
        return !name.startsWith("tm-");
    }

    /** The stored bans that still apply (bans recorded before Tastemaker was exempt are ignored). */
    static Set<String> onlyBannable(Set<String> stored) {
        Set<String> out = new HashSet<>();
        for (String name : stored) if (bannable(name)) out.add(name);
        return out;
    }

    /** A press counts as a skip only while the picture is fresh on screen. */
    static boolean isSkip(long shownForMs) {
        return shownForMs >= 0 && shownForMs < SKIP_WINDOW_MS;
    }

    /** The id inside a synced file name: "wh-abc123.jpg" → "abc123"; null for other names. */
    static String wallhavenId(String fileName) {
        for (Wallhaven.Kind kind : Wallhaven.Kind.values()) {
            if (fileName.startsWith(kind.prefix) && fileName.endsWith(".jpg")) {
                return fileName.substring(kind.prefix.length(), fileName.length() - 4);
            }
        }
        return null;
    }

    /** {@code fetched} with {@code added} appended, keeping only the newest {@code keep}. */
    static List<String> appendFetched(List<String> fetched, List<String> added, int keep) {
        LinkedHashSet<String> all = new LinkedHashSet<>(fetched);
        for (String id : added) {
            all.remove(id);
            all.add(id);
        }
        List<String> list = new ArrayList<>(all);
        return list.size() <= keep ? list : new ArrayList<>(list.subList(list.size() - keep, list.size()));
    }

    // ---- the store --------------------------------------------------------------------------------------------

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static Set<String> seen(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet(SEEN, Collections.<String>emptySet()));
    }

    static void saveSeen(Context ctx, Set<String> seen) {
        prefs(ctx).edit().putStringSet(SEEN, new HashSet<>(seen)).apply();
    }

    static Set<String> banned(Context ctx) {
        return onlyBannable(prefs(ctx).getStringSet(BANNED, Collections.<String>emptySet()));
    }

    /** Records a skip of {@code name}; true when that skip bans it (it is then in {@link #banned}). */
    static boolean recordSkip(Context ctx, String name) {
        if (!bannable(name)) return false;
        SharedPreferences p = prefs(ctx);
        Map<String, Integer> skips = new HashMap<>();
        for (String entry : p.getStringSet(SKIPS, Collections.<String>emptySet())) {
            int eq = entry.lastIndexOf('=');
            if (eq > 0) {
                try {
                    skips.put(entry.substring(0, eq), Integer.parseInt(entry.substring(eq + 1)));
                } catch (NumberFormatException ignored) {
                    // a damaged entry is dropped
                }
            }
        }
        boolean ban = skip(skips, name);
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Integer> e : skips.entrySet()) if (!ban || !e.getKey().equals(name)) out.add(e.getKey() + "=" + e.getValue());
        SharedPreferences.Editor edit = p.edit().putStringSet(SKIPS, out);
        if (ban) {
            Set<String> banned = banned(ctx);
            banned.add(name);
            edit.putStringSet(BANNED, banned);
        }
        edit.apply();
        return ban;
    }

    /** Wallhaven ids ever downloaded (newest last). */
    static List<String> fetched(Context ctx) {
        File file = new File(ctx.getFilesDir(), FETCHED_FILE);
        try {
            return file.isFile() ? new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8))
                    : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    static void addFetched(Context ctx, List<String> ids) {
        if (ids.isEmpty()) return;
        File file = new File(ctx.getFilesDir(), FETCHED_FILE), temp = new File(ctx.getFilesDir(), FETCHED_FILE + ".tmp");
        try {
            Files.write(temp.toPath(), appendFetched(fetched(ctx), ids, FETCHED_KEEP), StandardCharsets.UTF_8);
            if (!temp.renameTo(file)) temp.delete();
        } catch (Exception e) {
            temp.delete();   // the history is a nicety; a failed write only means a possible repeat
        }
    }
}
