package com.gathin.tvhome;

import android.util.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One news round from the TV (Alchemist fork): the six Google News feeds, the publishers' links for stories the
 * Worker hasn't had yet, and one POST of them to the Worker's /news/ingest. Blocking; NewsLine runs it off the main
 * thread every 30 minutes.
 */
final class NewsSync {
    private static final String TAG = "TvHome.News";
    private static final int PER_TOPIC = 8, PER_ROUND = 10, TIMEOUT_MS = 15_000, FEED_BYTES = 512 * 1024, REPLY_BYTES = 256 * 1024;
    /** Google's article page, where the decoder's signature lives, runs to about 600 KB. */
    private static final int PAGE_BYTES = 1024 * 1024;
    /** An article page; past this the paragraphs read so far are enough. */
    private static final int ARTICLE_BYTES = 1536 * 1024;
    private static final String UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Safari/537.36";

    private NewsSync() {}

    /**
     * Sends the stories whose ids aren't in {@code known}; returns the ids sent with their publisher's link, which the
     * caller adds to known (a story whose link didn't decode goes again next round).
     */
    static List<String> round(String workerBase, String token, Set<String> known) {
        Map<String, String> ua = Collections.singletonMap("User-Agent", UA);
        List<List<GoogleNews.Item>> lists = new ArrayList<>();
        for (String topic : GoogleNews.TOPICS) {
            try {
                lists.add(GoogleNews.parseFeed(text(Http.get(GoogleNews.feedUrl(topic), ua, TIMEOUT_MS, FEED_BYTES)), topic));
            } catch (IOException e) {
                Log.w(TAG, "feed " + topic + ": " + e.getMessage());
                lists.add(Collections.<GoogleNews.Item>emptyList());
            }
        }
        List<GoogleNews.Item> fresh = GoogleNews.fresh(lists, known, PER_TOPIC, PER_ROUND);
        List<String> sent = new ArrayList<>();
        if (fresh.isEmpty()) return sent;
        for (GoogleNews.Item it : fresh) {
            it.url = decode(it.id, ua);
            if (!it.url.isEmpty()) readArticle(it, ua);
        }
        Map<String, String> auth = new HashMap<>(ua);
        auth.put("Authorization", "Bearer " + token);
        try {
            Http.post(workerBase + "/news/ingest", auth, GoogleNews.ingestJson(fresh).getBytes(StandardCharsets.UTF_8),
                    "application/json", TIMEOUT_MS, 64 * 1024);
            for (GoogleNews.Item it : fresh) if (!it.url.isEmpty()) sent.add(it.id);   // undecoded ones are tried again
            Log.i(TAG, "sent " + sent.size() + " stories");
        } catch (IOException e) {
            Log.w(TAG, "ingest: " + e.getMessage());
        }
        return sent;
    }

    /** The publisher's URL for a Google article id, or "" when Google's page or decoder won't give it. */
    private static String decode(String id, Map<String, String> ua) {
        try {
            GoogleNews.Sigs sigs = GoogleNews.pageSigs(text(Http.get(GoogleNews.articleUrl(id), ua, TIMEOUT_MS, PAGE_BYTES)));
            if (sigs == null) return "";
            byte[] reply = Http.post(GoogleNews.BASE + "/_/DotsSplashUi/data/batchexecute", ua,
                    GoogleNews.decoderRequest(id, sigs.ts, sigs.sig).getBytes(StandardCharsets.UTF_8),
                    "application/x-www-form-urlencoded;charset=UTF-8", TIMEOUT_MS, REPLY_BYTES);
            String url = GoogleNews.parseDecoded(text(reply));
            return url == null ? "" : url;
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * The article's picture, description and text, read from home: some sites (NDTV) block the Worker on Cloudflare but
     * serve the TV. A page that won't load leaves them empty, and the Worker tries itself.
     */
    private static void readArticle(GoogleNews.Item it, Map<String, String> ua) {
        try {
            ArticlePage page = ArticlePage.extract(text(Http.get(it.url, ua, TIMEOUT_MS, ARTICLE_BYTES)), it.url);
            it.image = page.image;
            it.text = page.text;
            it.description = page.description;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "article: " + e.getClass().getSimpleName());
        }
    }

    private static String text(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }
}
