package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class NewsFeedTest {
    private static String story(String id, String topic, long published, String status) {
        return "{\"id\":\"" + id + "\",\"topic\":\"" + topic + "\",\"title\":\"T " + id + "\",\"source\":\"Mint\",\"published\":"
                + published + ",\"url\":\"https://x/" + id + "\",\"image\":\"https://i/" + id + ".jpg\",\"summary\":\"S\",\"status\":\"" + status + "\"}";
    }

    private static String reply(String... stories) {
        return "{\"updated\":1,\"stories\":[" + String.join(",", stories) + "]}";
    }

    @Test public void parseFullThinAndPending() {
        List<NewsFeed.Story> s = NewsFeed.parse(reply(story("a", "india", 10, "ok"), story("b", "gaming", 9, "thin"), story("c", "india", 8, "pending")));
        assertEquals(3, s.size());
        NewsFeed.Story a = s.get(0);
        assertEquals("a", a.id);
        assertEquals("india", a.topic);
        assertEquals("T a", a.title);
        assertEquals("Mint", a.source);
        assertEquals(10, a.published);
        assertEquals("https://x/a", a.url);
        assertEquals("https://i/a.jpg", a.image);
        assertEquals("S", a.summary);
        assertFalse(a.thin);
        assertTrue(s.get(1).thin);
        assertTrue(s.get(2).thin);
    }

    @Test public void parseBadJsonIsEmpty() {
        assertTrue(NewsFeed.parse("{").isEmpty());
        assertTrue(NewsFeed.parse(null).isEmpty());
    }

    @Test public void parseEmptyStoriesIsEmpty() {
        assertTrue(NewsFeed.parse(reply()).isEmpty());
        assertTrue(NewsFeed.parse("{\"updated\":1}").isEmpty());
    }

    @Test public void parseSkipsStoryWithoutTitle() {
        assertEquals(1, NewsFeed.parse(reply("{\"id\":\"x\",\"topic\":\"india\"}", story("a", "india", 1, "ok"))).size());
    }

    @Test public void rotationSpreadsTopics() {
        List<NewsFeed.Story> s = NewsFeed.parse(reply(story("1", "a", 50, "ok"), story("2", "a", 40, "ok"), story("3", "b", 30, "ok"),
                story("4", "a", 20, "ok"), story("5", "b", 10, "ok")));
        List<String> topics = new ArrayList<>();
        for (NewsFeed.Story x : NewsFeed.rotation(s)) topics.add(x.topic);
        assertEquals(Arrays.asList("a", "b", "a", "b", "a"), topics);
    }

    @Test public void ageStrings() {
        assertEquals("now", NewsFeed.age(1000, 1030));
        assertEquals("now", NewsFeed.age(1000, 900));
        assertEquals("12 min ago", NewsFeed.age(0, 720));
        assertEquals("3 h ago", NewsFeed.age(0, 3 * 3600));
        assertEquals("yesterday", NewsFeed.age(0, 30 * 3600));
    }

    @Test public void topicsOnlyPresentInFixedOrder() {
        List<NewsFeed.Story> s = NewsFeed.parse(reply(story("1", "gaming", 2, "ok"), story("2", "india", 1, "ok")));
        assertEquals(Arrays.asList("india", "gaming"), NewsFeed.topics(s));
    }

    @Test public void byTopicAllAndOne() {
        List<NewsFeed.Story> s = NewsFeed.parse(reply(story("1", "gaming", 2, "ok"), story("2", "india", 1, "ok")));
        assertEquals(2, NewsFeed.byTopic(s, "all").size());
        assertEquals("2", NewsFeed.byTopic(s, "india").get(0).id);
    }

    @Test public void labels() {
        assertEquals("India", NewsFeed.label("india"));
        assertEquals("Entertainment", NewsFeed.label("entertainment"));
    }
}
