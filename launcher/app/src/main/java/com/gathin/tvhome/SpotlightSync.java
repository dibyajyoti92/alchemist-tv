package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps Spotlight's cards current: the streaming and YouTube cards are fetched, compared with the cards on disk,
 * and only new art is downloaded. Runs on TastemakerSync's worker. {@link #plan} is pure and tested on the JVM.
 */
final class SpotlightSync {
    private static final String TAG = "SpotlightSync";
    private static final int MAX_STREAMING = 12, MAX_YOUTUBE = 8;
    private static final long WEEK_MS = 7L * 24 * 3600_000L;

    private SpotlightSync() { }

    private static final long INTERVAL_MS = 6 * 3600_000L;

    /** Every 6 h, cards or not: a sync that found nothing waits too, instead of retrying on each return to Home. */
    static boolean due(long nowMs, long lastRunMs) {
        return nowMs - lastRunMs >= INTERVAL_MS;
    }

    /** What a sync does: cards kept on disk (with fresh text), cards to download, files to delete. */
    static final class Plan {
        final List<Spotlight.Card> keep = new ArrayList<>(), add = new ArrayList<>();
        final List<String> deleteFiles = new ArrayList<>();
    }

    /**
     * A null fresh list means that fetch failed: its group keeps the cards it has (YouTube ones still leave after 7
     * days). Signed out, every YouTube card goes. Capped at 12 streaming and 8 YouTube cards.
     */
    static Plan plan(List<Spotlight.Card> existing, List<Spotlight.Card> streaming, List<Spotlight.Card> youtube,
                     boolean signedIn, long nowMs) {
        Plan plan = new Plan();
        List<Spotlight.Card> oldStreaming = new ArrayList<>(), oldYouTube = new ArrayList<>();
        for (Spotlight.Card c : existing) (c.source == Spotlight.Source.YOUTUBE ? oldYouTube : oldStreaming).add(c);
        merge(plan, oldStreaming, streaming, MAX_STREAMING, nowMs, false);
        merge(plan, oldYouTube, signedIn ? youtube : Collections.<Spotlight.Card>emptyList(), MAX_YOUTUBE, nowMs, true);
        return plan;
    }

    private static void merge(Plan plan, List<Spotlight.Card> old, List<Spotlight.Card> fresh, int max, long nowMs,
                              boolean youtube) {
        if (fresh == null) {
            for (Spotlight.Card c : old) {
                if (youtube && nowMs - c.published > WEEK_MS) plan.deleteFiles.add(c.file);
                else plan.keep.add(c);
            }
            return;
        }
        Set<String> onDisk = new HashSet<>(), wanted = new HashSet<>();
        for (Spotlight.Card c : old) onDisk.add(c.file);
        for (Spotlight.Card c : fresh.subList(0, Math.min(max, fresh.size()))) {
            if (!wanted.add(c.file)) continue;
            (onDisk.contains(c.file) ? plan.keep : plan.add).add(c);
        }
        for (Spotlight.Card c : old) if (!wanted.contains(c.file)) plan.deleteFiles.add(c.file);
    }

    /**
     * One sync. Each group's fetch failure leaves that group as it is; a Wikidata failure keeps the links the cards
     * already had. New art is downloaded only with room to spare. Returns true when pictures were added or deleted.
     */
    static boolean run(Context ctx, File folder, boolean roomy, long nowMs) throws IOException {
        List<Spotlight.Card> existing = new ArrayList<>();
        for (Spotlight.Card c : Spotlight.read(folder)) if (new File(folder, c.file).isFile()) existing.add(c);

        String key = ctx.getString(R.string.tmdb_key);
        List<Spotlight.Card> streaming = null;
        if (key.isEmpty()) {
            streaming = Collections.emptyList();
        } else {
            try {
                streaming = withLinks(SpotlightTmdb.fetch(key, nowMs), existing);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "streaming cards failed", e);
            }
        }

        boolean signedIn = YouTubeSignIn.signedIn(ctx);
        List<Spotlight.Card> youtube = null;
        if (signedIn) {
            try {
                String token = YouTubeSignIn.accessToken(ctx);
                if (token == null) signedIn = false;   // the grant was revoked: signed out now
                else youtube = SpotlightYouTube.fetch(ctx, token, nowMs);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "youtube cards failed", e);
            }
        }

        Plan plan = plan(existing, streaming, youtube, signedIn, nowMs);
        List<Spotlight.Card> cards = new ArrayList<>(plan.keep);
        int added = 0;
        if (roomy) {
            for (Spotlight.Card c : plan.add) {
                File target = new File(folder, c.file);
                boolean ok = TastemakerSync.download(ctx, c.artUrl, target);
                if (!ok && c.source == Spotlight.Source.YOUTUBE) {
                    // Not every video has a maxres thumbnail.
                    ok = TastemakerSync.download(ctx, c.artUrl.replace("maxresdefault", "hqdefault"), target);
                }
                if (ok) {
                    cards.add(c);
                    added++;
                }
            }
        }
        Spotlight.write(folder, cards);
        for (String file : plan.deleteFiles) new File(folder, file).delete();
        return added > 0 || !plan.deleteFiles.isEmpty();
    }

    /** Netflix and Prime Video title links from Wikidata; when Wikidata fails, a card keeps the link it had. */
    private static List<Spotlight.Card> withLinks(List<Spotlight.Card> fresh, List<Spotlight.Card> existing) {
        List<String> keys = new ArrayList<>();
        for (Spotlight.Card c : fresh) {
            String k = SpotlightLinks.tmdbKey(c.file);
            if (k != null && (c.source == Spotlight.Source.NETFLIX || c.source == Spotlight.Source.PRIME)) keys.add(k);
        }
        try {
            return SpotlightLinks.withLinks(fresh, SpotlightLinks.lookup(keys));
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "wikidata lookup failed", e);
        }
        Map<String, String> had = new HashMap<>();
        for (Spotlight.Card c : existing) if (c.uri != null) had.put(c.file, c.uri);
        List<Spotlight.Card> linked = new ArrayList<>();
        for (Spotlight.Card c : fresh) {
            String uri = had.get(c.file);
            linked.add(uri == null ? c : new Spotlight.Card(c.file, c.source, c.label, c.title, c.meta, c.synopsis, uri,
                    c.channel, c.published, c.artUrl, c.fetched));
        }
        return linked;
    }
}
