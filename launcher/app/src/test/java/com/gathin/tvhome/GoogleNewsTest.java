package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

public class GoogleNewsTest {
    private static String item(String title, String source, String link, String date) {
        return "<item><title>" + title + "</title><link>" + link + "</link><pubDate>" + date
                + "</pubDate><source url=\"https://x\">" + source + "</source></item>";
    }

    @Test public void parseFeedDecodesEntitiesStripsSourceAndReadsId() {
        String xml = "<rss><channel>" + item("Tata &amp; Sons &#39;plan&#39; - Mint", "Mint",
                "https://news.google.com/rss/articles/CBMiAbc?oc=5", "Thu, 12 Nov 2026 09:30:00 GMT") + "</channel></rss>";
        GoogleNews.Item s = GoogleNews.parseFeed(xml, "business").get(0);
        assertEquals("CBMiAbc", s.id);
        assertEquals("Tata & Sons 'plan'", s.title);
        assertEquals("Mint", s.source);
        assertEquals("business", s.topic);
        assertEquals(1794475800L, s.published);
        assertEquals("https://news.google.com/rss/articles/CBMiAbc?oc=5", s.glink);
    }

    @Test public void parseFeedKeepsADashInsideTheHeadline() {
        String xml = item("A - B - Mint", "Mint", "https://news.google.com/rss/articles/X1", "Thu, 12 Nov 2026 09:30:00 GMT");
        assertEquals("A - B", GoogleNews.parseFeed(xml, "india").get(0).title);
    }

    @Test public void parseFeedSkipsNonGoogleLinksAndJunk() {
        String xml = item("No link - Mint", "Mint", "https://example.com/a", "Thu, 12 Nov 2026 09:30:00 GMT");
        assertTrue(GoogleNews.parseFeed(xml, "india").isEmpty());
        assertTrue(GoogleNews.parseFeed(null, "india").isEmpty());
    }

    @Test public void pageSigsReadsSignatureAndTimestamp() {
        GoogleNews.Sigs s = GoogleNews.pageSigs("<c-wiz><div jscontroller=\"x\" data-n-a-sg=\"SIG\" data-n-a-ts=\"123\"></div>");
        assertEquals("SIG", s.sig);
        assertEquals("123", s.ts);
        assertNull(GoogleNews.pageSigs("<html></html>"));
    }

    @Test public void decoderRequestCarriesIdTimestampAndSignature() throws Exception {
        String body = URLDecoder.decode(GoogleNews.decoderRequest("CBMiAbc", "123", "SIG"), "UTF-8");
        assertTrue(body.startsWith("f.req="));
        assertTrue(body.contains("Fbv4je") && body.contains("garturlreq"));
        assertTrue(body.contains("\\\"CBMiAbc\\\",123,\\\"SIG\\\""));
    }

    @Test public void parseDecodedReadsThePublisherUrl() {
        String reply = ")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://www.thehindu.com/x.ece\\\",1]\",null,null,null,\"generic\"]]";
        assertEquals("https://www.thehindu.com/x.ece", GoogleNews.parseDecoded(reply));
        assertNull(GoogleNews.parseDecoded("nope"));
    }

    @Test public void feedUrlBuildsTopicAndSearchFeeds() {
        assertEquals("india,business,technology,entertainment,internet,gaming", String.join(",", GoogleNews.TOPICS));
        assertEquals("https://news.google.com/rss/headlines/section/topic/NATION?hl=en-IN&gl=IN&ceid=IN:en", GoogleNews.feedUrl("india"));
        assertTrue(GoogleNews.feedUrl("gaming").contains("/rss/search?q="));
        assertTrue(GoogleNews.feedUrl("gaming").endsWith("&hl=en-IN&gl=IN&ceid=IN:en"));
    }

    @Test public void freshTakesTopPerTopicSkipsKnownAndRepeatedTitlesAndCaps() {
        GoogleNews.Item a1 = new GoogleNews.Item("a1", "india", "Same story!", "S", 1, "g"),
                a2 = new GoogleNews.Item("a2", "india", "Two", "S", 1, "g"),
                a3 = new GoogleNews.Item("a3", "india", "Three", "S", 1, "g"),
                b1 = new GoogleNews.Item("b1", "business", "same story", "S", 1, "g"),
                b2 = new GoogleNews.Item("b2", "business", "Known", "S", 1, "g");
        List<List<GoogleNews.Item>> lists = Arrays.asList(Arrays.asList(a1, a2, a3), Arrays.asList(b1, b2));
        List<GoogleNews.Item> out = GoogleNews.fresh(lists, Collections.singleton("b2"), 2, 10);
        assertEquals(2, out.size());
        assertEquals("a1", out.get(0).id);
        assertEquals("a2", out.get(1).id);
        assertEquals(3, GoogleNews.fresh(lists, Collections.<String>emptySet(), 8, 3).size());
    }

    @Test public void ingestJsonListsTheStoriesWithTheirLinks() throws Exception {
        GoogleNews.Item a = new GoogleNews.Item("a1", "india", "T", "S", 5, "g");
        a.url = "https://x/y";
        JSONObject s = new JSONObject(GoogleNews.ingestJson(Collections.singletonList(a))).getJSONArray("stories").getJSONObject(0);
        assertEquals("a1", s.getString("id"));
        assertEquals(5, s.getLong("published"));
        assertEquals("https://x/y", s.getString("url"));
        assertEquals("g", s.getString("glink"));
        assertEquals(new String("T".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8), s.getString("title"));
    }

    @Test public void freshTakesTopicsInTurnsSoNoTopicIsStarved() {
        List<List<GoogleNews.Item>> lists = new java.util.ArrayList<>();
        for (String t : new String[]{"india", "business", "gaming"}) {
            List<GoogleNews.Item> l = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) l.add(new GoogleNews.Item(t + i, t, t + " story " + i, "S", 1, "g"));
            lists.add(l);
        }
        List<GoogleNews.Item> out = GoogleNews.fresh(lists, Collections.<String>emptySet(), 8, 6);
        StringBuilder topics = new StringBuilder();
        for (GoogleNews.Item it : out) topics.append(it.topic.charAt(0));
        assertEquals("ibgibg", topics.toString());
    }

    @Test public void ingestJsonCarriesThePagesPictureTextAndDescription() throws Exception {
        GoogleNews.Item a = new GoogleNews.Item("a1", "india", "T", "S", 5, "g");
        a.image = "https://i/x.jpg";
        a.text = "words";
        a.description = "d";
        JSONObject s = new JSONObject(GoogleNews.ingestJson(Collections.singletonList(a))).getJSONArray("stories").getJSONObject(0);
        assertEquals("https://i/x.jpg", s.getString("image"));
        assertEquals("words", s.getString("text"));
        assertEquals("d", s.getString("description"));
    }
}
