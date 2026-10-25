package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import org.junit.Test;

public class SpotlightLinksTest {

    @Test
    public void sparqlUsesTheRightProperties() throws Exception {
        String url = SpotlightLinks.sparqlUrl(Arrays.asList("tv:66732", "movie:603"));
        assertTrue(url.startsWith("https://query.wikidata.org/sparql?format=json&query="));
        String query = URLDecoder.decode(url.substring(url.indexOf("query=") + 6), StandardCharsets.UTF_8.name());
        for (String part : new String[]{"P4983", "P4947", "P1874", "P14462", "\"66732\"", "\"603\""}) {
            assertTrue(part + " missing from " + query, query.contains(part));
        }
    }

    @Test
    public void unsafeKeysStayOutOfTheQuery() throws Exception {
        String url = SpotlightLinks.sparqlUrl(Arrays.asList("tv:66732", "tv:1\" } DROP", "movie:abc"));
        String query = URLDecoder.decode(url.substring(url.indexOf("query=") + 6), StandardCharsets.UTF_8.name());
        assertTrue(query.contains("\"66732\""));
        assertTrue(!query.contains("DROP") && !query.contains("abc"));
    }

    @Test
    public void parsesSparqlBindings() throws Exception {
        String json = "{\"results\":{\"bindings\":["
                + "{\"kind\":{\"type\":\"literal\",\"value\":\"tv\"},\"tmdb\":{\"type\":\"literal\",\"value\":\"66732\"},"
                + "\"nf\":{\"type\":\"literal\",\"value\":\"80057281\"}},"
                + "{\"kind\":{\"type\":\"literal\",\"value\":\"movie\"},\"tmdb\":{\"type\":\"literal\",\"value\":\"603\"},"
                + "\"gti\":{\"type\":\"literal\",\"value\":\"amzn1.dv.gti.b36e93bf-6b7f-488f-a5f6-25477f25ade9\"}},"
                + "{\"kind\":{\"type\":\"literal\",\"value\":\"tv\"},\"tmdb\":{\"type\":\"literal\",\"value\":\"104877\"}}]}}";
        Map<String, String[]> ids = SpotlightLinks.parseSparql(json);
        assertEquals("80057281", ids.get("tv:66732")[0]);
        assertNull(ids.get("tv:66732")[1]);
        assertNull(ids.get("movie:603")[0]);
        assertEquals("amzn1.dv.gti.b36e93bf-6b7f-488f-a5f6-25477f25ade9", ids.get("movie:603")[1]);
        assertNull(ids.get("tv:104877")[0]);
    }

    @Test
    public void noIdFallsBackToAppHome() {
        assertNull(SpotlightLinks.uriFor(Spotlight.Source.NETFLIX, null, null));
        assertNull(SpotlightLinks.uriFor(Spotlight.Source.HOTSTAR, "80057281", null));
        assertNull(SpotlightLinks.uriFor(Spotlight.Source.SONYLIV, null, null));
        assertEquals("https://www.netflix.com/title/80057281",
                SpotlightLinks.uriFor(Spotlight.Source.NETFLIX, "80057281", null));
        assertEquals("https://app.primevideo.com/detail?gti=amzn1.dv.gti.b36e93bf-6b7f-488f-a5f6-25477f25ade9",
                SpotlightLinks.uriFor(Spotlight.Source.PRIME, null, "amzn1.dv.gti.b36e93bf-6b7f-488f-a5f6-25477f25ade9"));
        assertNull(SpotlightLinks.uriFor(Spotlight.Source.PRIME, null, "amzn1.dv.gti.bad"));
        assertNull(SpotlightLinks.uriFor(Spotlight.Source.NETFLIX, "80057281/../x", null));
    }

    @Test
    public void withLinksFillsKnownIdsOnly() {
        Spotlight.Card st = new Spotlight.Card("sp-netflix-tv-66732.jpg", Spotlight.Source.NETFLIX, "L", "Stranger Things",
                "", "", null, "", 0, "a", 1);
        Spotlight.Card other = new Spotlight.Card("sp-netflix-tv-5.jpg", Spotlight.Source.NETFLIX, "L", "Other",
                "", "", null, "", 0, "a", 1);
        Map<String, String[]> ids = new java.util.HashMap<>();
        ids.put("tv:66732", new String[]{"80057281", null});
        java.util.List<Spotlight.Card> linked = SpotlightLinks.withLinks(Arrays.asList(st, other), ids);
        assertEquals("https://www.netflix.com/title/80057281", linked.get(0).uri);
        assertEquals("Stranger Things", linked.get(0).title);
        assertNull(linked.get(1).uri);
    }

    @Test
    public void tmdbKeyComesFromTheFileName() {
        assertEquals("tv:66732", SpotlightLinks.tmdbKey("sp-netflix-tv-66732.jpg"));
        assertEquals("movie:603", SpotlightLinks.tmdbKey("sp-prime-movie-603.jpg"));
        assertNull(SpotlightLinks.tmdbKey("sp-youtube-video-dQw4w9WgXcQ.jpg"));
    }
}
