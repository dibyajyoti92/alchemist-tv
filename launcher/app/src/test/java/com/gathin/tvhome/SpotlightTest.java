package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class SpotlightTest {
    private static final long DAY = 24 * 3600_000L;

    private static Spotlight.Card netflix() {
        return new Spotlight.Card("sp-netflix-tv-66732.jpg", Spotlight.Source.NETFLIX, "POPULAR ON NETFLIX",
                "Stranger Things", "2025 · Sci-fi & Fantasy · Season 5", "A boy vanishes.",
                "https://www.netflix.com/title/80057281", "", 0, "https://image.tmdb.org/t/p/w1280/a.jpg", 1_761_000_000_000L);
    }

    private static Spotlight.Card youtube() {
        return new Spotlight.Card("sp-youtube-video-dQw4w9WgXcQ.jpg", Spotlight.Source.YOUTUBE, "NEW FROM VERITASIUM",
                "Why the sky is blue", "", "", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Veritasium",
                1_761_000_000_000L, "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", 1_761_000_500_000L);
    }

    private static void assertSame(Spotlight.Card a, Spotlight.Card b) {
        assertEquals(a.file, b.file);
        assertEquals(a.source, b.source);
        assertEquals(a.label, b.label);
        assertEquals(a.title, b.title);
        assertEquals(a.meta, b.meta);
        assertEquals(a.synopsis, b.synopsis);
        assertEquals(a.uri, b.uri);
        assertEquals(a.channel, b.channel);
        assertEquals(a.published, b.published);
        assertEquals(a.artUrl, b.artUrl);
        assertEquals(a.fetched, b.fetched);
    }

    @Test
    public void jsonRoundTripKeepsEveryField() {
        List<Spotlight.Card> back = Spotlight.parse(Spotlight.toJson(Arrays.asList(netflix(), youtube())));
        assertEquals(2, back.size());
        assertSame(netflix(), back.get(0));
        assertSame(youtube(), back.get(1));
    }

    @Test
    public void nullUriSurvivesTheRoundTrip() {
        Spotlight.Card c = new Spotlight.Card("sp-hotstar-tv-1.jpg", Spotlight.Source.HOTSTAR, "POPULAR ON JIOHOTSTAR",
                "Show", "", "", null, "", 0, "https://image.tmdb.org/t/p/w1280/b.jpg", 1);
        assertNull(Spotlight.parse(Spotlight.toJson(Arrays.asList(c))).get(0).uri);
    }

    @Test
    public void malformedOrUnknownEntriesAreSkipped() {
        assertTrue(Spotlight.parse("not json").isEmpty());
        String good = Spotlight.toJson(Arrays.asList(netflix()));
        String withBad = good.replace("\"cards\":[",
                "\"cards\":[{\"file\":\"sp-hulu-tv-1.jpg\",\"source\":\"hulu\",\"title\":\"x\"},"
                        + "{\"file\":\"../x.jpg\",\"source\":\"netflix\",\"title\":\"y\"},");
        List<Spotlight.Card> cards = Spotlight.parse(withBad);
        assertEquals(1, cards.size());
        assertEquals("sp-netflix-tv-66732.jpg", cards.get(0).file);
    }

    @Test
    public void rejectsUnsafeIds() {
        assertEquals("sp-netflix-tv-66732.jpg", Spotlight.fileName(Spotlight.Source.NETFLIX, "tv", "66732"));
        assertEquals("sp-youtube-video-dQw4w9WgXcQ.jpg",
                Spotlight.fileName(Spotlight.Source.YOUTUBE, "video", "dQw4w9WgXcQ"));
        for (String[] bad : new String[][]{{"NETFLIX", "tv", "../etc"}, {"NETFLIX", "tv", "12a"},
                {"YOUTUBE", "video", "short"}, {"NETFLIX", "../tv", "1"}}) {
            try {
                Spotlight.fileName(Spotlight.Source.valueOf(bad[0]), bad[1], bad[2]);
                fail("accepted " + Arrays.toString(bad));
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    @Test
    public void everyThirdIsACard() {
        assertFalse(Spotlight.cardTurn(0));
        assertFalse(Spotlight.cardTurn(1));
        assertTrue(Spotlight.cardTurn(2));
    }

    @Test
    public void ageReadsNaturally() {
        long now = 1_761_000_000_000L;
        assertEquals("today", Spotlight.ageText(now - 3 * 3600_000L, now));
        assertEquals("yesterday", Spotlight.ageText(now - 30 * 3600_000L, now));
        assertEquals("3 days ago", Spotlight.ageText(now - 3 * DAY, now));
    }

    @Test
    public void metaLineDependsOnTheSource() {
        long now = 1_761_000_000_000L + 2 * DAY;
        assertEquals("Veritasium · 2 days ago", Spotlight.metaLine(youtube(), now));
        assertEquals("2025 · Sci-fi & Fantasy · Season 5", Spotlight.metaLine(netflix(), now));
    }

    @Test
    public void kickerDropsTheRepeatedAppName() {
        assertEquals("POPULAR", Spotlight.kicker(netflix()));
        assertEquals("NEW FROM VERITASIUM", Spotlight.kicker(youtube()));
        Spotlight.Card prime = new Spotlight.Card("sp-prime-movie-1.jpg", Spotlight.Source.PRIME, "NEW ON PRIME VIDEO",
                "Film", "", "", null, "", 0, "a", 1);
        assertEquals("NEW", Spotlight.kicker(prime));
    }

    @Test
    public void sourcesLookUpByKey() {
        assertEquals(Spotlight.Source.PRIME, Spotlight.Source.byKey("prime"));
        assertNull(Spotlight.Source.byKey("hulu"));
        assertEquals("com.netflix.ninja", Spotlight.Source.NETFLIX.pkg);
    }
}
