package com.gathin.tvhome;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Spotlight (Alchemist fork): content cards played as wallpapers. Each card is an {@code sp-} picture in the theme's
 * wallpapers/ folder plus an entry in wallpapers/spotlight.json with its text and Watch link. No Android types, so
 * it is tested on the JVM.
 */
final class Spotlight {
    static final String PREFIX = "sp-";
    static final String FILE_NAME = "spotlight.json";
    private static final Pattern TMDB_ID = Pattern.compile("^[0-9]{1,10}$");
    private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern KIND = Pattern.compile("^(tv|movie|video)$");
    private static final long DAY_MS = 24 * 3600_000L;

    private Spotlight() { }

    /** The apps a card can come from. tmdbProvider is TMDB's watch-provider id for India; 0 for YouTube. */
    enum Source {
        NETFLIX("netflix", "Netflix", "com.netflix.ninja", 8, 0xFFE50914),
        PRIME("prime", "Prime Video", "com.amazon.amazonvideo.livingroom", 119, 0xFF00A8E1),
        HOTSTAR("hotstar", "JioHotstar", "in.startv.hotstar", 122, 0xFF1F80E0),
        SONYLIV("sonyliv", "SonyLIV", "com.sonyliv", 237, 0xFFF5A623),
        YOUTUBE("youtube", "YouTube", "com.google.android.youtube.tv", 0, 0xFFFF0000);

        final String key, app, pkg;
        final int tmdbProvider, color;

        Source(String key, String app, String pkg, int tmdbProvider, int color) {
            this.key = key;
            this.app = app;
            this.pkg = pkg;
            this.tmdbProvider = tmdbProvider;
            this.color = color;
        }

        static Source byKey(String key) {
            for (Source s : values()) if (s.key.equals(key)) return s;
            return null;
        }
    }

    /** One card. uri is null when only the app's home can be opened; channel and published are YouTube's. */
    static final class Card {
        final String file, label, title, meta, synopsis, uri, channel, artUrl;
        final Source source;
        final long published, fetched;

        Card(String file, Source source, String label, String title, String meta, String synopsis, String uri,
             String channel, long published, String artUrl, long fetched) {
            this.file = file;
            this.source = source;
            this.label = label;
            this.title = title;
            this.meta = meta;
            this.synopsis = synopsis;
            this.uri = uri;
            this.channel = channel;
            this.published = published;
            this.artUrl = artUrl;
            this.fetched = fetched;
        }
    }

    /** {@code sp-<source>-<kind>-<id>.jpg}; the id comes from the network, so anything but a plain id is refused. */
    static String fileName(Source source, String kind, String id) {
        boolean ok = kind != null && id != null && KIND.matcher(kind).matches()
                && (source == Source.YOUTUBE ? VIDEO_ID : TMDB_ID).matcher(id).matches();
        if (!ok) throw new IllegalArgumentException("unsafe card id " + kind + "/" + id);
        return PREFIX + source.key + "-" + kind + "-" + id + ".jpg";
    }

    /** Mixed mode: a card after two normal pictures. */
    static boolean cardTurn(int changesSinceCard) {
        return changesSinceCard >= 2;
    }

    static String ageText(long publishedMs, long nowMs) {
        long days = Math.max(0, nowMs - publishedMs) / DAY_MS;
        if (days == 0) return "today";
        if (days == 1) return "yesterday";
        return days + " days ago";
    }

    /** The line under the title: YouTube's channel and age (worked out when shown), else the stored meta. */
    static String metaLine(Card c, long nowMs) {
        return c.source == Source.YOUTUBE ? c.channel + " · " + ageText(c.published, nowMs) : c.meta;
    }

    /** The hero's top line after the app's name: "POPULAR ON NETFLIX" reads "NETFLIX · POPULAR" on screen. */
    static String kicker(Card c) {
        String suffix = " ON " + c.source.app.toUpperCase(java.util.Locale.ROOT);
        return c.label.endsWith(suffix) ? c.label.substring(0, c.label.length() - suffix.length()) : c.label;
    }

    static String toJson(List<Card> cards) {
        try {
            JSONArray list = new JSONArray();
            for (Card c : cards) {
                list.put(new JSONObject()
                        .put("file", c.file).put("source", c.source.key).put("label", c.label).put("title", c.title)
                        .put("meta", c.meta).put("synopsis", c.synopsis).put("uri", c.uri == null ? JSONObject.NULL : c.uri)
                        .put("channel", c.channel).put("published", c.published).put("art", c.artUrl)
                        .put("fetched", c.fetched));
            }
            return new JSONObject().put("version", 1).put("cards", list).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);   // only thrown for non-finite numbers, which a card never has
        }
    }

    /** The cards in {@code json}; a malformed file is no cards, and an entry with an unknown source or file is skipped. */
    static List<Card> parse(String json) {
        List<Card> cards = new ArrayList<>();
        try {
            JSONArray list = new JSONObject(json).getJSONArray("cards");
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                Source source = Source.byKey(o.optString("source"));
                String file = o.optString("file");
                if (source == null || !file.startsWith(PREFIX + source.key + "-") || file.contains("/")) continue;
                cards.add(new Card(file, source, o.optString("label"), o.optString("title"), o.optString("meta"),
                        o.optString("synopsis"), o.isNull("uri") ? null : o.optString("uri", null),
                        o.optString("channel"), o.optLong("published"), o.optString("art"), o.optLong("fetched")));
            }
        } catch (JSONException e) {
            return Collections.emptyList();
        }
        return cards;
    }

    /** {@code folder}/spotlight.json, or no cards when it is missing or unreadable. */
    static List<Card> read(File folder) {
        File file = new File(folder, FILE_NAME);
        if (!file.isFile()) return Collections.emptyList();
        try {
            return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    /** Replaces spotlight.json in one rename, so Home never reads half a file. */
    static void write(File folder, List<Card> cards) throws IOException {
        File temp = new File(folder, FILE_NAME + ".tmp");
        Files.write(temp.toPath(), toJson(cards).getBytes(StandardCharsets.UTF_8));
        if (!temp.renameTo(new File(folder, FILE_NAME))) {
            temp.delete();
            throw new IOException("could not replace " + FILE_NAME);
        }
    }
}
