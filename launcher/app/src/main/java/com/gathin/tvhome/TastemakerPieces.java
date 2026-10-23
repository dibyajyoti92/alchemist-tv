package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The Tastemaker gallery as wallpaper pieces (tastemaker_sync): parses the Supabase list, keeps landscape
 * images, decides what to download and delete, and writes the caption lines. No Android types, so it is
 * tested on the JVM.
 */
final class TastemakerPieces {
    static final String SITE = "https://alchemistinc.in";
    static final double MIN_ASPECT = 1.3;
    private static final Pattern SAFE_ID = Pattern.compile("^[0-9a-f-]{36}$");
    private static final String PREFIX = "tm-";
    private static final String SUFFIX = ".jpg";

    private TastemakerPieces() { }

    static final class Piece {
        final String id, title, url;
        final int width, height;

        Piece(String id, String title, String url, int width, int height) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.width = width;
            this.height = height;
        }
    }

    static final class Diff {
        final List<Piece> download;
        final List<String> delete;
        final boolean capped;

        Diff(List<Piece> download, List<String> delete, boolean capped) {
            this.download = download;
            this.delete = delete;
            this.capped = capped;
        }
    }

    /**
     * Landscape images from the list, in input order (newest first). A body that is not a JSON array throws,
     * so a malformed or truncated response aborts the sync instead of looking like an empty gallery (which
     * would delete the whole cache); a valid {@code []} gives an empty list and a bad element is skipped.
     */
    static List<Piece> parse(String json) throws JSONException {
        if (json == null) throw new JSONException("no body");
        List<Piece> pieces = new ArrayList<>();
        JSONArray array = new JSONArray(json);
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row == null || !"image".equals(text(row, "kind"))) continue;
            String id = text(row, "id");
            String url = text(row, "original_url");
            int width = row.optInt("width");
            int height = row.optInt("height");
            if (!SAFE_ID.matcher(id).matches() || url.isEmpty() || height <= 0
                    || (double) width / height < MIN_ASPECT) continue;
            pieces.add(new Piece(id, text(row, "title"), absoluteUrl(url), width, height));
        }
        return pieces;
    }

    // Android's optString returns "null" for a JSON null; stock org.json returns the fallback.
    private static String text(JSONObject row, String key) {
        return row.isNull(key) ? "" : row.optString(key, "");
    }

    static String absoluteUrl(String relativeOrAbsolute) {
        return relativeOrAbsolute.startsWith("/") ? SITE + relativeOrAbsolute : relativeOrAbsolute;
    }

    static String fileName(String id) {
        return PREFIX + id + SUFFIX;
    }

    /** Ids of the finished {@code tm-<id>.jpg} files; {@code .part} downloads and other names are ignored. */
    static Set<String> cachedIds(String[] fileNames) {
        Set<String> ids = new HashSet<>();
        if (fileNames == null) return ids;
        for (String name : fileNames) {
            if (name == null || !name.startsWith(PREFIX) || !name.endsWith(SUFFIX)) continue;
            String id = name.substring(PREFIX.length(), name.length() - SUFFIX.length());
            if (SAFE_ID.matcher(id).matches()) ids.add(id);
        }
        return ids;
    }

    /**
     * Keeps the newest {@code maxFiles} live pieces: downloads the missing ones (newest first, at most
     * {@code maxDownloads}; {@code capped} when more are waiting) and deletes every cached id outside them.
     */
    static Diff diff(List<Piece> live, Set<String> cached, int maxDownloads, int maxFiles) {
        List<Piece> target = live.subList(0, Math.min(maxFiles, live.size()));
        Set<String> targetIds = new HashSet<>();
        List<Piece> missing = new ArrayList<>();
        for (Piece piece : target) {
            targetIds.add(piece.id);
            if (!cached.contains(piece.id)) missing.add(piece);
        }
        List<String> delete = new ArrayList<>();
        for (String id : cached) if (!targetIds.contains(id)) delete.add(id);
        boolean capped = missing.size() > maxDownloads;
        return new Diff(capped ? new ArrayList<>(missing.subList(0, maxDownloads)) : missing, delete, capped);
    }

    /** One captions.txt line per piece: "filename<TAB>from the tastemaker · title" (no dot when untitled). */
    static List<String> captionLines(List<Piece> kept) {
        List<String> lines = new ArrayList<>();
        for (Piece piece : kept) {
            String title = piece.title.replaceAll("[\\t\\r\\n]", " ").trim();
            lines.add(fileName(piece.id) + "\tfrom the tastemaker" + (title.isEmpty() ? "" : " · " + title));
        }
        return lines;
    }
}
