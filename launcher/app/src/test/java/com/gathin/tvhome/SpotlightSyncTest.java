package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

public class SpotlightSyncTest {
    private static final long DAY = 24 * 3600_000L;
    private static final long NOW = 1_761_000_000_000L;

    private static Spotlight.Card tv(String source, int id, String title) {
        Spotlight.Source s = Spotlight.Source.byKey(source);
        return new Spotlight.Card(Spotlight.fileName(s, "tv", String.valueOf(id)), s, "POPULAR ON X", title, "", "",
                null, "", 0, "https://image.tmdb.org/t/p/w1280/" + id + ".jpg", NOW);
    }

    private static Spotlight.Card yt(String id, double daysAgo) {
        return new Spotlight.Card(Spotlight.fileName(Spotlight.Source.YOUTUBE, "video", id), Spotlight.Source.YOUTUBE,
                "NEW FROM C", id, "", "", "https://www.youtube.com/watch?v=" + id, "C", NOW - (long) (daysAgo * DAY),
                "https://i.ytimg.com/vi/" + id + "/maxresdefault.jpg", NOW);
    }

    private static Set<String> files(List<Spotlight.Card> cards) {
        Set<String> names = new HashSet<>();
        for (Spotlight.Card c : cards) names.add(c.file);
        return names;
    }

    private static final String V1 = "aaaaaaaaaa1", V2 = "aaaaaaaaaa2", V3 = "aaaaaaaaaa3", V4 = "aaaaaaaaaa4";

    @Test
    public void failedSourceKeepsItsCards() {
        List<Spotlight.Card> existing = Arrays.asList(tv("netflix", 1, "A"), tv("netflix", 2, "B"), tv("netflix", 3, "C"),
                yt(V1, 1), yt(V2, 2));
        SpotlightSync.Plan plan = SpotlightSync.plan(existing, null, Arrays.asList(yt(V3, 0.5), yt(V4, 1.5)), true, NOW);
        assertEquals(files(Arrays.asList(tv("netflix", 1, ""), tv("netflix", 2, ""), tv("netflix", 3, ""))), files(plan.keep));
        assertEquals(files(Arrays.asList(yt(V3, 0), yt(V4, 0))), files(plan.add));
        assertEquals(new HashSet<>(Arrays.asList(yt(V1, 0).file, yt(V2, 0).file)), new HashSet<>(plan.deleteFiles));
    }

    @Test
    public void signedOutDropsYouTubeCards() {
        List<Spotlight.Card> existing = Arrays.asList(tv("prime", 1, "A"), yt(V1, 1));
        SpotlightSync.Plan plan = SpotlightSync.plan(existing, Arrays.asList(tv("prime", 1, "A")), null, false, NOW);
        assertEquals(Collections.singleton(tv("prime", 1, "").file), files(plan.keep));
        assertTrue(plan.add.isEmpty());
        assertEquals(Arrays.asList(yt(V1, 0).file), plan.deleteFiles);
    }

    @Test
    public void freshListsReplaceStaleCards() {
        List<Spotlight.Card> existing = Arrays.asList(tv("netflix", 1, "Old title"), tv("netflix", 2, "Gone"));
        SpotlightSync.Plan plan = SpotlightSync.plan(existing,
                Arrays.asList(tv("netflix", 1, "New title"), tv("netflix", 3, "New")), Collections.emptyList(), true, NOW);
        assertEquals(1, plan.keep.size());
        assertEquals("New title", plan.keep.get(0).title);   // kept on disk, text refreshed
        assertEquals(Collections.singleton(tv("netflix", 3, "").file), files(plan.add));
        assertEquals(Arrays.asList(tv("netflix", 2, "").file), plan.deleteFiles);
    }

    @Test
    public void oldYouTubeCardsArePrunedEvenOnFailure() {
        List<Spotlight.Card> existing = Arrays.asList(yt(V1, 8), yt(V2, 2));
        SpotlightSync.Plan plan = SpotlightSync.plan(existing, Collections.emptyList(), null, true, NOW);
        assertEquals(Collections.singleton(yt(V2, 0).file), files(plan.keep));
        assertEquals(Arrays.asList(yt(V1, 0).file), plan.deleteFiles);
    }

    @Test
    public void dueEverySixHoursEvenWithNoCards() {
        assertTrue(SpotlightSync.due(NOW, 0));
        assertTrue(SpotlightSync.due(NOW, NOW - 6 * 3600_000L));
        // A sync that found nothing must not retry on every return to Home.
        assertTrue(!SpotlightSync.due(NOW, NOW - 3600_000L));
    }

    @Test
    public void capsAtTwentyCards() {
        List<Spotlight.Card> streaming = new ArrayList<>();
        for (int i = 1; i <= 15; i++) streaming.add(tv("netflix", i, "T" + i));
        List<Spotlight.Card> youtube = new ArrayList<>();
        for (int i = 0; i < 10; i++) youtube.add(yt("bbbbbbbbbb" + i, 0.1 * i));
        SpotlightSync.Plan plan = SpotlightSync.plan(Collections.emptyList(), streaming, youtube, true, NOW);
        int yt = 0;
        for (Spotlight.Card c : plan.add) if (c.source == Spotlight.Source.YOUTUBE) yt++;
        assertEquals(20, plan.add.size());
        assertEquals(8, yt);
    }
}
