package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Random 4K general, safe-for-work pictures from Wallhaven as a rolling set of {@code wh-<id>.jpg} wallpapers:
 * parses the search answer, picks what to download and which old files to drop. No Android types, so it is
 * tested on the JVM.
 */
final class Wallhaven {
    /** General only (not anime, not people), SFW only, exactly 3840x2160 at 16:9, in random order. */
    static final String SEARCH_URL = "https://wallhaven.cc/api/v1/search?categories=100&purity=100"
            + "&resolutions=3840x2160&ratios=16x9&sorting=random";
    static final int MAX_DOWNLOADS = 10;
    static final int MAX_FILES = 30;
    static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final Pattern SAFE_ID = Pattern.compile("^[a-z0-9]{4,10}$");
    private static final String HOST = "https://w.wallhaven.cc/";
    static final String PREFIX = "wh-";
    private static final String SUFFIX = ".jpg";

    private Wallhaven() { }

    /**
     * SFW pictures are wh- files, at most 30 kept; NSFW ones (only with the PIN-unlocked NSFW mode) are wn- files,
     * at most 70. With NSFW on a sync fetches 7 NSFW to 3 SFW, so the kept set settles at 70 % NSFW.
     */
    enum Kind {
        SFW("wh-", "100", "sfw", MAX_FILES), NSFW("wn-", "001", "nsfw", 70);

        final String prefix, purityParam, purity;
        final int maxFiles;

        Kind(String prefix, String purityParam, String purity, int maxFiles) {
            this.prefix = prefix;
            this.purityParam = purityParam;
            this.purity = purity;
            this.maxFiles = maxFiles;
        }

        String searchUrl() {
            return searchUrl(RANDOM, 1);
        }

        /** {@link #TOPLIST} (the year's most favourited), {@link #FAVORITES} (all time) or {@link #RANDOM}. */
        String searchUrl(String sorting, int page) {
            return "https://wallhaven.cc/api/v1/search?categories=100&purity=" + purityParam
                    + "&resolutions=3840x2160&ratios=16x9&sorting=" + sorting + "&page=" + Math.max(1, page);
        }
    }

    /** "Fetch new wallpapers": a batch twice the usual, 20 SFW with NSFW off; 6 SFW and 14 NSFW with it on. */
    static int fetchNowDownloads(Kind kind, boolean nsfw) {
        return 2 * downloads(kind, nsfw);
    }

    static final String TOPLIST = "toplist&topRange=1y", FAVORITES = "favorites", RANDOM = "random";

    /** meta.last_page of a search answer, at least 1. */
    static int lastPage(String json) {
        try {
            JSONObject meta = new JSONObject(json).optJSONObject("meta");
            return meta == null ? 1 : Math.max(1, meta.optInt("last_page", 1));
        } catch (JSONException e) {
            return 1;
        }
    }

    /**
     * Which files go when a kind is over its cap: pictures already seen first (oldest first), then unseen ones
     * by age, so a fresh batch never pushes out pictures not yet shown while seen ones remain.
     */
    static List<String> evict(Map<String, Long> modified, Set<String> seen, int keep) {
        List<String> names = new ArrayList<>(modified.keySet());
        Collections.sort(names, (a, b) -> {
            boolean sa = seen.contains(a), sb = seen.contains(b);
            if (sa != sb) return sa ? -1 : 1;
            int byTime = Long.compare(modified.get(a), modified.get(b));
            return byTime != 0 ? byTime : a.compareTo(b);
        });
        return names.subList(0, Math.max(0, names.size() - keep));
    }

    /** New pictures per sync: 10 SFW with NSFW off; 3 SFW and 7 NSFW with it on. */
    static int downloads(Kind kind, boolean nsfw) {
        if (!nsfw) return kind == Kind.SFW ? MAX_DOWNLOADS : 0;
        return kind == Kind.NSFW ? 7 : 3;
    }

    static final class Wall {
        final String id, url;

        Wall(String id, String url) {
            this.id = id;
            this.url = url;
        }
    }

    /**
     * The rows that are still 3840x2160, general, SFW, from Wallhaven's image host and at most 20 MB, whatever
     * the query asked for. A body without a {@code data} array throws, so a broken answer aborts the sync and
     * deletes nothing.
     */
    static List<Wall> parse(String json) throws JSONException {
        return parse(json, Kind.SFW);
    }

    /** As {@link #parse(String)}, keeping only rows of {@code kind}'s purity. */
    static List<Wall> parse(String json, Kind kind) throws JSONException {
        if (json == null) throw new JSONException("no body");
        JSONArray data = new JSONObject(json).getJSONArray("data");
        List<Wall> walls = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject row = data.optJSONObject(i);
            if (row == null) continue;
            String id = row.optString("id", "");
            String path = row.optString("path", "");
            long size = row.optLong("file_size", -1);
            if (!"3840x2160".equals(row.optString("resolution")) || !"general".equals(row.optString("category"))
                    || !kind.purity.equals(row.optString("purity")) || !SAFE_ID.matcher(id).matches()
                    || !path.startsWith(HOST) || size <= 0 || size > MAX_BYTES) continue;
            walls.add(new Wall(id, path));
        }
        return walls;
    }

    /** Every NSFW file in a listing, finished or partial (wn-*.jpg, wn-*.jpg.part), for the mode's switch-off. */
    static List<String> nsfwFiles(String[] fileNames) {
        List<String> found = new ArrayList<>();
        if (fileNames == null) return found;
        for (String name : fileNames) if (name != null && name.startsWith(Kind.NSFW.prefix)) found.add(name);
        return found;
    }

    static String fileName(String id) {
        return fileName(Kind.SFW, id);
    }

    static String fileName(Kind kind, String id) {
        return kind.prefix + id + SUFFIX;
    }

    /** Ids of the finished {@code wh-<id>.jpg} files; other names are ignored. */
    static Set<String> cachedIds(String[] fileNames) {
        return cachedIds(fileNames, Kind.SFW);
    }

    static Set<String> cachedIds(String[] fileNames, Kind kind) {
        Set<String> ids = new HashSet<>();
        if (fileNames == null) return ids;
        for (String name : fileNames) {
            if (name == null || !name.startsWith(kind.prefix) || !name.endsWith(SUFFIX)) continue;
            String id = name.substring(kind.prefix.length(), name.length() - SUFFIX.length());
            if (SAFE_ID.matcher(id).matches()) ids.add(id);
        }
        return ids;
    }

    /** Due 6 hours after the last good sync, or at once while fewer than {@link #MAX_DOWNLOADS} are cached. */
    static boolean due(long nowMs, long lastOkMs, int cached, long intervalMs) {
        return cached < MAX_DOWNLOADS || nowMs - lastOkMs >= intervalMs;
    }

    /** Up to {@code max} found pictures that are not cached yet (each id once), in the answer's random order. */
    static List<Wall> toDownload(List<Wall> found, Set<String> cached, int max) {
        List<Wall> picked = new ArrayList<>();
        Set<String> seen = new HashSet<>(cached);
        for (Wall wall : found) {
            if (picked.size() >= max) break;
            if (seen.add(wall.id)) picked.add(wall);
        }
        return picked;
    }

    /** The oldest names (by modification time) beyond the newest {@code keep}; ties go by name. */
    static List<String> oldest(Map<String, Long> modified, int keep) {
        List<String> names = new ArrayList<>(modified.keySet());
        Collections.sort(names, (a, b) -> {
            int byTime = Long.compare(modified.get(a), modified.get(b));
            return byTime != 0 ? byTime : a.compareTo(b);
        });
        return names.subList(0, Math.max(0, names.size() - keep));
    }

    /** One captions.txt line per cached id, sorted: "wh-<id>.jpg<TAB>from wallhaven". */
    static List<String> captionLines(Set<String> ids) {
        return captionLines(ids, Kind.SFW);
    }

    static List<String> captionLines(Set<String> ids, Kind kind) {
        List<String> lines = new ArrayList<>();
        for (String id : new TreeSet<>(ids)) lines.add(fileName(kind, id) + "\tfrom wallhaven");
        return lines;
    }
}
