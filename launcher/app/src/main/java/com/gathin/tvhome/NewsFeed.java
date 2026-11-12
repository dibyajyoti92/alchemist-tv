package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The Worker's /news reply as stories, and how Home and the deck order and label them (Alchemist fork). */
final class NewsFeed {
    private NewsFeed() {}

    static final List<String> ORDER = Arrays.asList(GoogleNews.TOPICS);
    private static final String[] LABELS = {"India", "Business", "Technology", "Entertainment", "Internet", "Gaming"};
    private static final int[] COLORS = {0xFFFFB86B, 0xFF7FD6A4, 0xFF9FD6FF, 0xFFF29BD0, 0xFFB6A6FF, 0xFFFF8A80};

    static final class Story {
        final String id, topic, title, source, url, image, summary;
        final long published;
        /** No summary yet or none possible ("thin" or "pending"): the deck shows the headline layout. */
        final boolean thin;

        Story(String id, String topic, String title, String source, String url, String image, String summary,
              long published, boolean thin) {
            this.id = id;
            this.topic = topic;
            this.title = title;
            this.source = source;
            this.url = url;
            this.image = image;
            this.summary = summary;
            this.published = published;
            this.thin = thin;
        }
    }

    /** Empty on null, bad JSON or no stories; stories without an id or a title are skipped. */
    static List<Story> parse(String json) {
        List<Story> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONArray list = new JSONObject(json).optJSONArray("stories");
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                JSONObject s = list.optJSONObject(i);
                if (s == null) continue;
                String id = s.optString("id"), title = s.optString("title");
                if (id.isEmpty() || title.isEmpty()) continue;
                out.add(new Story(id, s.optString("topic"), title, s.optString("source"), s.optString("url"),
                        s.optString("image"), s.optString("summary"), s.optLong("published"),
                        !"ok".equals(s.optString("status"))));
            }
        } catch (JSONException e) {
            return new ArrayList<>();
        }
        return out;
    }

    /** Home's order: newest first, but never the same topic twice in a row while another topic is left. */
    static List<Story> rotation(List<Story> stories) {
        List<Story> left = new ArrayList<>(stories), out = new ArrayList<>();
        Collections.sort(left, (a, b) -> Long.compare(b.published, a.published));
        String last = null;
        while (!left.isEmpty()) {
            int pick = 0;
            for (int i = 0; i < left.size(); i++) {
                if (!left.get(i).topic.equals(last)) {
                    pick = i;
                    break;
                }
            }
            Story s = left.remove(pick);
            out.add(s);
            last = s.topic;
        }
        return out;
    }

    /** "now" (also for a clock that runs a little behind), "12 min ago", "3 h ago", else "yesterday". */
    static String age(long publishedSec, long nowSec) {
        long d = nowSec - publishedSec;
        if (d < 60) return "now";
        if (d < 3600) return (d / 60) + " min ago";
        if (d < 24 * 3600) return (d / 3600) + " h ago";
        return "yesterday";
    }

    /** The topics that have stories, in the deck's fixed order. */
    static List<String> topics(List<Story> stories) {
        List<String> out = new ArrayList<>();
        for (String t : ORDER) {
            for (Story s : stories) {
                if (s.topic.equals(t)) {
                    out.add(t);
                    break;
                }
            }
        }
        return out;
    }

    static List<Story> byTopic(List<Story> stories, String topic) {
        if ("all".equals(topic)) return new ArrayList<>(stories);
        List<Story> out = new ArrayList<>();
        for (Story s : stories) if (s.topic.equals(topic)) out.add(s);
        return out;
    }

    static String label(String topic) {
        int i = ORDER.indexOf(topic);
        return i < 0 ? topic : LABELS[i];
    }

    /** The topic's dot colour in the meta line, and the thin layout's tint. */
    static int color(String topic) {
        int i = ORDER.indexOf(topic);
        return i < 0 ? 0xFFFFFFFF : COLORS[i];
    }
}
