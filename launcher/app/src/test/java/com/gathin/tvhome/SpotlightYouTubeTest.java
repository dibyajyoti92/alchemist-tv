package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class SpotlightYouTubeTest {
    private static final long HOUR = 3600_000L, DAY = 24 * HOUR;
    private static final long NOW = OffsetDateTime.parse("2026-10-25T12:00:00+00:00").toInstant().toEpochMilli();

    private static String entry(String id, String title, String published) {
        return "<entry><id>yt:video:" + id + "</id><yt:videoId>" + id + "</yt:videoId>"
                + "<yt:channelId>UCK8sQmJBp8GCxrOtXWBpyEA</yt:channelId><title>" + title + "</title>"
                + "<author><name>Google</name><uri>https://www.youtube.com/channel/UCK8sQmJBp8GCxrOtXWBpyEA</uri></author>"
                + "<published>" + published + "</published></entry>";
    }

    private static String feed(String... entries) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<feed xmlns:yt=\"http://www.youtube.com/xml/schemas/2015\" xmlns:media=\"http://search.yahoo.com/mrss/\""
                + " xmlns=\"http://www.w3.org/2005/Atom\"><yt:channelId>UCK8sQmJBp8GCxrOtXWBpyEA</yt:channelId>"
                + "<title>Google</title><author><name>Google</name></author>" + String.join("", entries) + "</feed>";
    }

    @Test
    public void parsesSubscriptionPage() throws Exception {
        String json = "{\"nextPageToken\":\"CDIQAA\",\"items\":["
                + "{\"snippet\":{\"title\":\"Veritasium\",\"resourceId\":{\"kind\":\"youtube#channel\",\"channelId\":\"UCHnyfMqiRRG1u-2MsSQLbXA\"}}},"
                + "{\"snippet\":{\"title\":\"Google\",\"resourceId\":{\"kind\":\"youtube#channel\",\"channelId\":\"UCK8sQmJBp8GCxrOtXWBpyEA\"}}}]}";
        assertEquals(Arrays.asList("UCHnyfMqiRRG1u-2MsSQLbXA", "UCK8sQmJBp8GCxrOtXWBpyEA"), SpotlightYouTube.parseChannelIds(json));
        assertEquals("CDIQAA", SpotlightYouTube.nextPageToken(json));
        assertEquals("", SpotlightYouTube.nextPageToken("{\"items\":[]}"));
    }

    @Test
    public void parsesFeedEntries() throws Exception {
        List<SpotlightYouTube.Video> videos = SpotlightYouTube.parseFeed(feed(
                entry("I7Nlw9rSCeo", "Avengers fans assemble ⚡", "2026-10-23T16:03:39+00:00"),
                entry("dQw4w9WgXcQ", "Second &amp; last", "2026-10-20T08:00:00+00:00")));
        assertEquals(2, videos.size());
        SpotlightYouTube.Video v = videos.get(0);
        assertEquals("I7Nlw9rSCeo", v.id);
        assertEquals("Avengers fans assemble ⚡", v.title);
        assertEquals("Google", v.channel);
        assertEquals("UCK8sQmJBp8GCxrOtXWBpyEA", v.channelId);
        assertEquals(OffsetDateTime.parse("2026-10-23T16:03:39+00:00").toInstant().toEpochMilli(), v.published);
        assertEquals("Second & last", videos.get(1).title);
    }

    @Test
    public void refusesDoctype() {
        String evil = "<?xml version=\"1.0\"?><!DOCTYPE feed [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + feed(entry("I7Nlw9rSCeo", "&x;", "2026-10-23T16:03:39+00:00")).substring(38);
        try {
            SpotlightYouTube.parseFeed(evil);
            fail("parsed a DOCTYPE");
        } catch (IOException expected) {
        }
    }

    @Test
    public void malformedFeedThrows() {
        try {
            SpotlightYouTube.parseFeed("<feed><entry>");
            fail("parsed broken XML");
        } catch (IOException expected) {
        }
    }

    @Test
    public void skipsBadVideoIds() throws Exception {
        List<SpotlightYouTube.Video> videos = SpotlightYouTube.parseFeed(feed(
                entry("../../etc/x", "bad", "2026-10-23T16:03:39+00:00"),
                entry("I7Nlw9rSCeo", "good", "2026-10-23T16:03:39+00:00")));
        assertEquals(1, videos.size());
        assertEquals("good", videos.get(0).title);
    }

    private static SpotlightYouTube.Video v(String id, String channel, double daysAgo) {
        return new SpotlightYouTube.Video(id, id, channel, "UC" + channel, NOW - (long) (daysAgo * DAY));
    }

    @Test
    public void pickKeepsEightNewestTwoPerChannel() {
        List<SpotlightYouTube.Video> all = new ArrayList<>(Arrays.asList(
                v("a1", "A", 1), v("a2", "A", 2), v("a3", "A", 3), v("a4", "A", 9),
                v("b1", "B", 0.5), v("b2", "B", 4), v("b3", "B", 5),
                v("c1", "C", 6), v("c2", "C", 8), v("c3", "C", 1.5)));
        List<String> ids = new ArrayList<>();
        for (SpotlightYouTube.Video x : SpotlightYouTube.pick(all, NOW)) ids.add(x.id);
        assertEquals(Arrays.asList("b1", "a1", "c3", "a2", "b2", "c1"), ids);
    }

    @Test
    public void pickStopsAtEight() {
        List<SpotlightYouTube.Video> all = new ArrayList<>();
        for (int i = 0; i < 10; i++) all.add(v("v" + i, "ch" + i, i * 0.1));
        assertEquals(8, SpotlightYouTube.pick(all, NOW).size());
    }

    @Test
    public void urls() {
        assertEquals("https://www.googleapis.com/youtube/v3/subscriptions?part=snippet&mine=true&maxResults=50&order=relevance",
                SpotlightYouTube.subscriptionsUrl(""));
        assertEquals("https://www.googleapis.com/youtube/v3/subscriptions?part=snippet&mine=true&maxResults=50&order=relevance&pageToken=CDIQAA",
                SpotlightYouTube.subscriptionsUrl("CDIQAA"));
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=UCK8sQmJBp8GCxrOtXWBpyEA",
                SpotlightYouTube.feedUrl("UCK8sQmJBp8GCxrOtXWBpyEA"));
    }
}
