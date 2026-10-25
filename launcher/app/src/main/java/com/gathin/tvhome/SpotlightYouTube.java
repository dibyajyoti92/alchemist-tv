package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Spotlight's YouTube cards: new videos from the owner's subscriptions. The subscription list comes from the Data API
 * (signed in, once a day); the videos from each channel's public feed, which costs no API quota. Parsing and picking
 * are pure and tested on the JVM.
 */
final class SpotlightYouTube {
    private static final String TAG = "SpotlightYouTube";
    private static final String ATOM = "http://www.w3.org/2005/Atom", YT = "http://www.youtube.com/xml/schemas/2015";
    private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern CHANNEL_ID = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");
    private static final long WEEK_MS = 7L * 24 * 3600_000L, DAY_MS = 24 * 3600_000L;
    private static final int MAX_VIDEOS = 8, PER_CHANNEL = 2, MAX_CHANNELS = 60, MAX_PAGES = 4;
    private static final String PREFS = "spotlight", CHANNELS = "yt_channels", CHANNELS_AT = "yt_channels_at";

    private SpotlightYouTube() { }

    static final class Video {
        final String id, title, channel, channelId;
        final long published;

        Video(String id, String title, String channel, String channelId, long published) {
            this.id = id;
            this.title = title;
            this.channel = channel;
            this.channelId = channelId;
            this.published = published;
        }
    }

    static String subscriptionsUrl(String pageToken) {
        return "https://www.googleapis.com/youtube/v3/subscriptions?part=snippet&mine=true&maxResults=50&order=relevance"
                + (pageToken.isEmpty() ? "" : "&pageToken=" + pageToken);
    }

    static String feedUrl(String channelId) {
        return "https://www.youtube.com/feeds/videos.xml?channel_id=" + channelId;
    }

    static List<String> parseChannelIds(String json) throws JSONException {
        List<String> ids = new ArrayList<>();
        JSONArray items = new JSONObject(json).optJSONArray("items");
        if (items == null) return ids;
        for (int i = 0; i < items.length(); i++) {
            JSONObject snippet = items.getJSONObject(i).optJSONObject("snippet");
            JSONObject resource = snippet == null ? null : snippet.optJSONObject("resourceId");
            String id = resource == null ? "" : resource.optString("channelId");
            if (CHANNEL_ID.matcher(id).matches()) ids.add(id);
        }
        return ids;
    }

    static String nextPageToken(String json) throws JSONException {
        return new JSONObject(json).optString("nextPageToken");
    }

    /** A channel's feed entries. A DOCTYPE is refused before parsing, so no entity in a feed is ever expanded. */
    static List<Video> parseFeed(String xml) throws IOException {
        if (xml.contains("<!DOCTYPE") || xml.contains("<!doctype")) throw new IOException("feed has a DOCTYPE");
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IOException("unreadable feed", e);
        }
        List<Video> videos = new ArrayList<>();
        NodeList entries = doc.getElementsByTagNameNS(ATOM, "entry");
        for (int i = 0; i < entries.getLength(); i++) {
            Element e = (Element) entries.item(i);
            String id = text(e, YT, "videoId");
            if (!VIDEO_ID.matcher(id).matches()) continue;
            Element author = (Element) e.getElementsByTagNameNS(ATOM, "author").item(0);
            long published;
            try {
                published = OffsetDateTime.parse(text(e, ATOM, "published")).toInstant().toEpochMilli();
            } catch (DateTimeParseException ex) {
                continue;
            }
            videos.add(new Video(id, text(e, ATOM, "title"), author == null ? "" : text(author, ATOM, "name"),
                    text(e, YT, "channelId"), published));
        }
        return videos;
    }

    private static String text(Element parent, String ns, String name) {
        NodeList list = parent.getElementsByTagNameNS(ns, name);
        return list.getLength() == 0 ? "" : list.item(0).getTextContent().trim();
    }

    /** The 8 newest videos of the last 7 days, at most 2 from any one channel. */
    static List<Video> pick(List<Video> all, long nowMs) {
        List<Video> recent = new ArrayList<>();
        for (Video v : all) if (v.published <= nowMs && nowMs - v.published <= WEEK_MS) recent.add(v);
        recent.sort((a, b) -> Long.compare(b.published, a.published));
        Map<String, Integer> perChannel = new HashMap<>();
        List<Video> kept = new ArrayList<>();
        for (Video v : recent) {
            if (kept.size() == MAX_VIDEOS) break;
            int n = perChannel.getOrDefault(v.channelId, 0);
            if (n == PER_CHANNEL) continue;
            perChannel.put(v.channelId, n + 1);
            kept.add(v);
        }
        return kept;
    }

    /**
     * The subscribed channels, most relevant first, at most 60: cached for a day, so the Data API is asked once a day
     * (about 4 quota units of the 10,000 free).
     */
    static List<String> channels(Context ctx, String accessToken, long nowMs) throws IOException {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String cached = prefs.getString(CHANNELS, "");
        if (!cached.isEmpty() && nowMs - prefs.getLong(CHANNELS_AT, 0) < DAY_MS) return Arrays.asList(cached.split(","));
        Map<String, String> auth = Collections.singletonMap("Authorization", "Bearer " + accessToken);
        List<String> ids = new ArrayList<>();
        String token = "";
        try {
            for (int page = 0; page < MAX_PAGES && ids.size() < MAX_CHANNELS; page++) {
                String json = new String(Http.get(subscriptionsUrl(token), auth, 20_000, 1024 * 1024), StandardCharsets.UTF_8);
                ids.addAll(parseChannelIds(json));
                token = nextPageToken(json);
                if (token.isEmpty()) break;
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        if (ids.size() > MAX_CHANNELS) ids = new ArrayList<>(ids.subList(0, MAX_CHANNELS));
        prefs.edit().putString(CHANNELS, String.join(",", ids)).putLong(CHANNELS_AT, nowMs).apply();
        return ids;
    }

    /** Forgets the cached channel list (sign-out). */
    static void forget(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CHANNELS).remove(CHANNELS_AT).apply();
    }

    /**
     * The YouTube cards now. One failing feed is skipped; when every feed fails this throws, so the sync keeps the
     * cards it has.
     */
    static List<Spotlight.Card> fetch(Context ctx, String accessToken, long nowMs) throws IOException {
        List<String> ids = channels(ctx, accessToken, nowMs);
        List<Video> all = new ArrayList<>();
        int ok = 0;
        for (String id : ids) {
            try {
                all.addAll(parseFeed(new String(Http.get(feedUrl(id), Collections.<String, String>emptyMap(), 15_000,
                        512 * 1024), StandardCharsets.UTF_8)));
                ok++;
            } catch (IOException e) {
                Log.w(TAG, "feed failed for " + id, e);
            }
        }
        if (ok == 0 && !ids.isEmpty()) throw new IOException("every YouTube feed failed");
        List<Spotlight.Card> cards = new ArrayList<>();
        for (Video v : pick(all, nowMs)) {
            cards.add(new Spotlight.Card(Spotlight.fileName(Spotlight.Source.YOUTUBE, "video", v.id),
                    Spotlight.Source.YOUTUBE, "NEW FROM " + v.channel.toUpperCase(Locale.ROOT), v.title, "", "",
                    "https://www.youtube.com/watch?v=" + v.id, v.channel, v.published,
                    "https://i.ytimg.com/vi/" + v.id + "/maxresdefault.jpg", nowMs));
        }
        return cards;
    }
}
