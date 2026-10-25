package com.gathin.tvhome;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Spotlight's streaming cards: TMDB's most popular titles on each app in India (not the owner's own picks, which a
 * sideloaded launcher cannot read). The parsing and picking are pure and tested on the JVM; {@link #fetch} is the
 * network path.
 */
final class SpotlightTmdb {
    private static final String API = "https://api.themoviedb.org/3/";
    private static final String IMAGES = "https://image.tmdb.org/t/p/w1280";
    private static final int PER_APP = 3;
    private static final int MAX_SYNOPSIS = 160;
    private static final long NEW_MS = 30L * 24 * 3600_000L;
    private static final Set<String> ABBREVIATIONS = new HashSet<>(Arrays.asList("mr", "mrs", "ms", "dr", "st", "jr", "sr", "vs"));

    private SpotlightTmdb() { }

    static final class Title {
        final int id;
        final String kind, name, overview, date, backdrop;
        final double popularity;

        Title(int id, String kind, String name, String overview, String date, double popularity, String backdrop) {
            this.id = id;
            this.kind = kind;
            this.name = name;
            this.overview = overview;
            this.date = date;
            this.popularity = popularity;
            this.backdrop = backdrop;
        }
    }

    static String discoverUrl(String key, Spotlight.Source s, String kind) {
        return API + "discover/" + kind + "?api_key=" + key + "&with_watch_providers=" + s.tmdbProvider
                + "&watch_region=IN&sort_by=popularity.desc&language=en-US&page=1";
    }

    static String detailsUrl(String key, String kind, int id) {
        return API + kind + "/" + id + "?api_key=" + key + "&language=en-US";
    }

    /** One discover page; rows without a backdrop or an overview are no use as a card and are skipped. */
    static List<Title> parseDiscover(String json, String kind) throws JSONException {
        List<Title> titles = new ArrayList<>();
        JSONArray results = new JSONObject(json).getJSONArray("results");
        boolean tv = "tv".equals(kind);
        for (int i = 0; i < results.length(); i++) {
            JSONObject o = results.optJSONObject(i);
            if (o == null) continue;
            String backdrop = o.isNull("backdrop_path") ? "" : o.optString("backdrop_path");
            String overview = o.optString("overview").trim();
            int id = o.optInt("id");
            if (backdrop.isEmpty() || overview.isEmpty() || id <= 0) continue;
            titles.add(new Title(id, kind, o.optString(tv ? "name" : "title"), overview,
                    o.optString(tv ? "first_air_date" : "release_date"), o.optDouble("popularity", 0), backdrop));
        }
        return titles;
    }

    /**
     * The {@code perApp} most popular titles of each app, apps in enum order; a title already kept for an earlier app
     * (same id and kind) is left to that app, and the next one is taken instead.
     */
    static Map<Spotlight.Source, List<Title>> pick(Map<Spotlight.Source, List<Title>> perSource, int perApp) {
        Map<Spotlight.Source, List<Title>> picked = new EnumMap<>(Spotlight.Source.class);
        Set<String> taken = new HashSet<>();
        for (Spotlight.Source s : Spotlight.Source.values()) {
            List<Title> titles = perSource.get(s);
            if (titles == null) continue;
            List<Title> sorted = new ArrayList<>(titles);
            sorted.sort((a, b) -> Double.compare(b.popularity, a.popularity));
            List<Title> kept = new ArrayList<>();
            for (Title t : sorted) {
                if (kept.size() == perApp) break;
                if (taken.add(t.kind + ":" + t.id)) kept.add(t);
            }
            picked.put(s, kept);
        }
        return picked;
    }

    /** NEW ON <APP> within 30 days of its first air or release date, else POPULAR ON <APP>; no numeric rank. */
    static String label(Spotlight.Source s, String date, long nowMs) {
        String app = s.app.toUpperCase(Locale.ROOT);
        long at = dayMs(date);
        return at >= 0 && nowMs >= at && nowMs - at <= NEW_MS ? "NEW ON " + app : "POPULAR ON " + app;
    }

    private static long dayMs(String date) {
        if (date == null || date.isEmpty()) return -1;
        try {
            return LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    /** The overview's first sentence, at most 160 characters; a longer one is cut at a word and ends in "…". */
    static String oneSentence(String overview) {
        if (overview == null) return "";
        String text = overview.trim().replaceAll("\\s+", " ");
        int end = text.length();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '।') {
                end = i + 1;
                break;
            }
            if ((c == '.' || c == '!' || c == '?') && (i + 1 == text.length() || text.charAt(i + 1) == ' ')
                    && !(c == '.' && abbreviation(text, i))) {
                end = i + 1;
                break;
            }
        }
        String sentence = text.substring(0, end);
        if (sentence.length() <= MAX_SYNOPSIS) return sentence;
        String cut = sentence.substring(0, MAX_SYNOPSIS - 1);
        int space = cut.lastIndexOf(' ');
        if (space > 0) cut = cut.substring(0, space);
        return cut.replaceAll("[\\s,;:.\\-–—]+$", "") + "…";
    }

    private static boolean abbreviation(String text, int dot) {
        int start = text.lastIndexOf(' ', dot - 1) + 1;
        return ABBREVIATIONS.contains(text.substring(start, dot).toLowerCase(Locale.ROOT));
    }

    /** "2025 · Sci-Fi & Fantasy · Season 5" for a series, "1999 · Action · 2h 16m" for a film; missing parts are left out. */
    static String metaFromDetails(String json, String kind) throws JSONException {
        JSONObject o = new JSONObject(json);
        List<String> parts = new ArrayList<>();
        boolean tv = "tv".equals(kind);
        // A series shows the year of its latest season, so a long-running show reads as current.
        String date = tv ? o.optString("last_air_date", o.optString("first_air_date")) : o.optString("release_date");
        if (date.isEmpty() && tv) date = o.optString("first_air_date");
        if (date.length() >= 4) parts.add(date.substring(0, 4));
        JSONArray genres = o.optJSONArray("genres");
        if (genres != null && genres.length() > 0) {
            String genre = genres.getJSONObject(0).optString("name");
            if (!genre.isEmpty()) parts.add(genre);
        }
        if (tv) {
            int seasons = o.optInt("number_of_seasons");
            if (seasons > 0) parts.add("Season " + seasons);
        } else {
            int runtime = o.optInt("runtime");
            if (runtime > 0) parts.add(runtime >= 60 ? (runtime / 60) + "h " + (runtime % 60) + "m" : runtime + "m");
        }
        return String.join(" · ", parts);
    }

    /**
     * The streaming cards now: discover (TV and films) for each app, then details for the kept titles. One failing
     * request skips that list; only when every discover request fails does this throw, so the sync keeps the
     * cards it has. Watch links are filled in later (SpotlightLinks).
     */
    static List<Spotlight.Card> fetch(String key, long nowMs) throws IOException {
        Map<Spotlight.Source, List<Title>> per = new EnumMap<>(Spotlight.Source.class);
        int ok = 0;
        IOException last = null;
        for (Spotlight.Source s : Spotlight.Source.values()) {
            if (s.tmdbProvider == 0) continue;
            List<Title> titles = new ArrayList<>();
            for (String kind : new String[]{"tv", "movie"}) {
                try {
                    titles.addAll(parseDiscover(get(discoverUrl(key, s, kind)), kind));
                    ok++;
                } catch (IOException | JSONException e) {
                    last = e instanceof IOException ? (IOException) e : new IOException(e);
                }
            }
            per.put(s, titles);
        }
        if (ok == 0) throw last != null ? last : new IOException("no TMDB results");
        List<Spotlight.Card> cards = new ArrayList<>();
        for (Map.Entry<Spotlight.Source, List<Title>> e : pick(per, PER_APP).entrySet()) {
            for (Title t : e.getValue()) {
                String meta = "";
                try {
                    meta = metaFromDetails(get(detailsUrl(key, t.kind, t.id)), t.kind);
                } catch (IOException | JSONException ignored) {
                    // the card still works without its meta line
                }
                cards.add(new Spotlight.Card(Spotlight.fileName(e.getKey(), t.kind, String.valueOf(t.id)), e.getKey(),
                        label(e.getKey(), t.date, nowMs), t.name, meta, oneSentence(t.overview), null, "", 0,
                        IMAGES + t.backdrop, nowMs));
            }
        }
        return cards;
    }

    private static String get(String url) throws IOException {
        return new String(Http.get(url, Collections.<String, String>emptyMap(), 20_000, 2 * 1024 * 1024),
                StandardCharsets.UTF_8);
    }
}
