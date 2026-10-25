package com.gathin.tvhome;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Where a card's Watch button goes. Netflix and Prime Video title pages need the app's own id, which Wikidata links
 * to TMDB ids (Netflix ID P1874, Prime Video GTI P14462); JioHotstar, SonyLIV and titles without an id open the app.
 * Link forms verified on the OnePlus Q1 (Android TV 11), 25 Oct 2026.
 */
final class SpotlightLinks {
    private static final Pattern KEY = Pattern.compile("^(tv|movie):([0-9]{1,10})$");
    private static final Pattern FILE = Pattern.compile("^sp-[a-z]+-(tv|movie)-([0-9]{1,10})\\.jpg$");
    private static final Pattern NETFLIX_ID = Pattern.compile("^[0-9]{5,10}$");
    private static final Pattern GTI = Pattern.compile("^amzn1\\.dv\\.gti\\.[0-9a-f-]{36}$");
    private static final Map<String, String> AGENT = Collections.singletonMap("User-Agent", "AlchemistTV/1.0 (personal launcher)");

    private SpotlightLinks() { }

    /** "tv:66732" for {@code sp-netflix-tv-66732.jpg}; null for a YouTube card or any other name. */
    static String tmdbKey(String file) {
        Matcher m = FILE.matcher(file);
        return m.matches() ? m.group(1) + ":" + m.group(2) : null;
    }

    /** One Wikidata query for all the keys; anything that is not a plain "tv:<id>" or "movie:<id>" is left out. */
    static String sparqlUrl(List<String> tmdbKeys) {
        StringBuilder tv = new StringBuilder(), movie = new StringBuilder();
        for (String key : tmdbKeys) {
            Matcher m = KEY.matcher(key);
            if (!m.matches()) continue;
            ("tv".equals(m.group(1)) ? tv : movie).append(" \"").append(m.group(2)).append('"');
        }
        String query = "SELECT ?kind ?tmdb ?nf ?gti WHERE {"
                + " { VALUES ?tmdb {" + tv + " } ?item wdt:P4983 ?tmdb . BIND(\"tv\" AS ?kind) }"
                + " UNION { VALUES ?tmdb {" + movie + " } ?item wdt:P4947 ?tmdb . BIND(\"movie\" AS ?kind) }"
                + " OPTIONAL { ?item wdt:P1874 ?nf } OPTIONAL { ?item wdt:P14462 ?gti } }";
        try {
            return "https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(query, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);   // UTF-8 is always there
        }
    }

    /** key → {Netflix id or null, Prime Video GTI or null}; the first value seen for a key wins. */
    static Map<String, String[]> parseSparql(String json) throws JSONException {
        Map<String, String[]> ids = new HashMap<>();
        JSONArray rows = new JSONObject(json).getJSONObject("results").getJSONArray("bindings");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String key = value(row, "kind") + ":" + value(row, "tmdb");
            String[] pair = ids.get(key);
            if (pair == null) ids.put(key, pair = new String[2]);
            if (pair[0] == null) pair[0] = value(row, "nf");
            if (pair[1] == null) pair[1] = value(row, "gti");
        }
        return ids;
    }

    private static String value(JSONObject row, String name) {
        JSONObject cell = row.optJSONObject(name);
        return cell == null ? null : cell.optString("value", null);
    }

    /** The title page for Netflix or Prime Video when Wikidata gave a well-formed id; null opens the app's home. */
    static String uriFor(Spotlight.Source s, String netflixId, String primeGti) {
        if (s == Spotlight.Source.NETFLIX && netflixId != null && NETFLIX_ID.matcher(netflixId).matches()) {
            return "https://www.netflix.com/title/" + netflixId;
        }
        if (s == Spotlight.Source.PRIME && primeGti != null && GTI.matcher(primeGti).matches()) {
            return "https://app.primevideo.com/detail?gti=" + primeGti;
        }
        return null;
    }

    /** Wikidata ids for the streaming cards' TMDB keys. */
    static Map<String, String[]> lookup(List<String> tmdbKeys) throws IOException {
        if (tmdbKeys.isEmpty()) return Collections.emptyMap();
        try {
            return parseSparql(new String(Http.get(sparqlUrl(tmdbKeys), AGENT, 30_000, 1024 * 1024), StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** The streaming cards with their Watch links filled in where Wikidata knows the app's id. */
    static List<Spotlight.Card> withLinks(List<Spotlight.Card> cards, Map<String, String[]> ids) {
        List<Spotlight.Card> linked = new ArrayList<>();
        for (Spotlight.Card c : cards) {
            String key = tmdbKey(c.file);
            String[] pair = key == null ? null : ids.get(key);
            String uri = pair == null ? c.uri : uriFor(c.source, pair[0], pair[1]);
            linked.add(uri == null && c.uri == null || uri != null && uri.equals(c.uri) ? c
                    : new Spotlight.Card(c.file, c.source, c.label, c.title, c.meta, c.synopsis, uri, c.channel,
                    c.published, c.artUrl, c.fetched));
        }
        return linked;
    }

    /**
     * What Watch starts: the title page in the app when there is a link it accepts, else the app's own launch
     * activity; null when the app is not installed.
     */
    static Intent intent(PackageManager pm, Spotlight.Card c) {
        if (c.uri != null) {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(c.uri)).setPackage(c.source.pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (pm.resolveActivity(view, 0) != null) return view;
        }
        Intent open = pm.getLeanbackLaunchIntentForPackage(c.source.pkg);
        if (open == null) open = pm.getLaunchIntentForPackage(c.source.pkg);
        return open == null ? null : open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
