package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class SpotlightTmdbTest {
    private static final long NOW = LocalDate.of(2026, 10, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();

    private static SpotlightTmdb.Title t(int id, double popularity) {
        return new SpotlightTmdb.Title(id, "tv", "Show " + id, "Overview.", "2026-01-01", popularity, "/b" + id + ".jpg");
    }

    @Test
    public void parseSkipsRowsWithoutArtOrOverview() throws Exception {
        String json = "{\"results\":["
                + "{\"id\":66732,\"name\":\"Stranger Things\",\"overview\":\"A boy vanishes.\",\"first_air_date\":\"2016-07-15\","
                + "\"popularity\":310.5,\"backdrop_path\":\"/56v2KjBlU4XaOv9rVYEQypROD7P.jpg\"},"
                + "{\"id\":2,\"name\":\"No art\",\"overview\":\"x\",\"backdrop_path\":null,\"popularity\":9},"
                + "{\"id\":3,\"name\":\"No overview\",\"overview\":\"\",\"backdrop_path\":\"/c.jpg\",\"popularity\":9}]}";
        List<SpotlightTmdb.Title> titles = SpotlightTmdb.parseDiscover(json, "tv");
        assertEquals(1, titles.size());
        SpotlightTmdb.Title st = titles.get(0);
        assertEquals(66732, st.id);
        assertEquals("tv", st.kind);
        assertEquals("Stranger Things", st.name);
        assertEquals("2016-07-15", st.date);
        assertEquals("/56v2KjBlU4XaOv9rVYEQypROD7P.jpg", st.backdrop);
    }

    @Test
    public void parseReadsMovieTitlesAndDates() throws Exception {
        String json = "{\"results\":[{\"id\":603,\"title\":\"The Matrix\",\"overview\":\"Neo.\",\"release_date\":\"1999-03-31\","
                + "\"popularity\":50,\"backdrop_path\":\"/m.jpg\"}]}";
        SpotlightTmdb.Title m = SpotlightTmdb.parseDiscover(json, "movie").get(0);
        assertEquals("The Matrix", m.name);
        assertEquals("1999-03-31", m.date);
        assertEquals("movie", m.kind);
    }

    @Test
    public void pickTakesThreePerAppWithoutDuplicates() {
        Map<Spotlight.Source, List<SpotlightTmdb.Title>> per = new EnumMap<>(Spotlight.Source.class);
        per.put(Spotlight.Source.NETFLIX, new ArrayList<>(Arrays.asList(t(1, 10), t(2, 90), t(3, 50), t(4, 70))));
        per.put(Spotlight.Source.PRIME, new ArrayList<>(Arrays.asList(t(2, 90), t(5, 80), t(6, 60), t(7, 40), t(8, 30))));
        Map<Spotlight.Source, List<SpotlightTmdb.Title>> picked = SpotlightTmdb.pick(per, 3);
        assertEquals(Arrays.asList(2, 4, 3), ids(picked.get(Spotlight.Source.NETFLIX)));
        assertEquals(Arrays.asList(5, 6, 7), ids(picked.get(Spotlight.Source.PRIME)));
    }

    @Test
    public void sameIdOfAnotherKindIsNotADuplicate() {
        Map<Spotlight.Source, List<SpotlightTmdb.Title>> per = new EnumMap<>(Spotlight.Source.class);
        per.put(Spotlight.Source.NETFLIX, Arrays.asList(t(1, 10)));
        per.put(Spotlight.Source.PRIME, Arrays.asList(
                new SpotlightTmdb.Title(1, "movie", "Film", "O.", "", 5, "/f.jpg")));
        assertEquals(1, SpotlightTmdb.pick(per, 3).get(Spotlight.Source.PRIME).size());
    }

    private static List<Integer> ids(List<SpotlightTmdb.Title> titles) {
        List<Integer> ids = new ArrayList<>();
        for (SpotlightTmdb.Title t : titles) ids.add(t.id);
        return ids;
    }

    @Test
    public void labelNewWithinThirtyDays() {
        assertEquals("NEW ON NETFLIX", SpotlightTmdb.label(Spotlight.Source.NETFLIX, "2026-10-15", NOW));
        assertEquals("POPULAR ON NETFLIX", SpotlightTmdb.label(Spotlight.Source.NETFLIX, "2025-09-20", NOW));
        assertEquals("POPULAR ON NETFLIX", SpotlightTmdb.label(Spotlight.Source.NETFLIX, "", NOW));
        assertEquals("POPULAR ON NETFLIX", SpotlightTmdb.label(Spotlight.Source.NETFLIX, "2027-01-01", NOW));
        assertEquals("NEW ON PRIME VIDEO", SpotlightTmdb.label(Spotlight.Source.PRIME, "2026-10-01", NOW));
    }

    @Test
    public void synopsisCutsCleanly() {
        assertEquals("A boy vanishes.", SpotlightTmdb.oneSentence("A boy vanishes. A town searches."));
        assertEquals("", SpotlightTmdb.oneSentence(""));
        assertEquals("", SpotlightTmdb.oneSentence(null));
        assertEquals("एक लड़का गायब हो जाता है।", SpotlightTmdb.oneSentence("एक लड़का गायब हो जाता है। गाँव खोजता है।"));
        StringBuilder longText = new StringBuilder();
        while (longText.length() < 300) longText.append("word ");
        String cut = SpotlightTmdb.oneSentence(longText.toString());
        assertTrue(cut.length() <= 160);
        assertTrue(cut.endsWith("…"));
        assertTrue(cut.endsWith("word…"));
        assertEquals("Dr. Who returns.", SpotlightTmdb.oneSentence("Dr. Who returns. Then more."));
    }

    @Test
    public void metaForSeriesAndMovie() throws Exception {
        assertEquals("2025 · Sci-Fi & Fantasy · Season 5", SpotlightTmdb.metaFromDetails(
                "{\"first_air_date\":\"2016-07-15\",\"last_air_date\":\"2025-12-31\","
                        + "\"genres\":[{\"name\":\"Sci-Fi & Fantasy\"},{\"name\":\"Drama\"}],\"number_of_seasons\":5}", "tv"));
        assertEquals("1999 · Action · 2h 16m", SpotlightTmdb.metaFromDetails(
                "{\"release_date\":\"1999-03-31\",\"genres\":[{\"name\":\"Action\"}],\"runtime\":136}", "movie"));
        assertEquals("Drama", SpotlightTmdb.metaFromDetails("{\"genres\":[{\"name\":\"Drama\"}]}", "movie"));
        assertEquals("2024 · 45m", SpotlightTmdb.metaFromDetails("{\"release_date\":\"2024-02-02\",\"runtime\":45}", "movie"));
    }

    @Test
    public void urlsCarryProviderAndRegion() {
        String url = SpotlightTmdb.discoverUrl("KEY", Spotlight.Source.NETFLIX, "tv");
        assertTrue(url.startsWith("https://api.themoviedb.org/3/discover/tv?api_key=KEY"));
        assertTrue(url.contains("with_watch_providers=8"));
        assertTrue(url.contains("watch_region=IN"));
        assertTrue(url.contains("sort_by=popularity.desc"));
        assertEquals("https://api.themoviedb.org/3/movie/603?api_key=KEY&language=en-US",
                SpotlightTmdb.detailsUrl("KEY", "movie", 603));
    }
}
