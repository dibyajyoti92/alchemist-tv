package com.gathin.tvhome;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Google News for the news teaser (Alchemist fork). Google blocks Cloudflare, so the TV reads the six India feeds and
 * turns Google's article links into the publishers' own from its home connection, then hands the new stories to the
 * owner's Worker, which summarises them. Pure parsing here; NewsLine does the fetching.
 */
final class GoogleNews {
    private GoogleNews() {}

    static final String BASE = "https://news.google.com";
    static final String LOCALE = "hl=en-IN&gl=IN&ceid=IN:en";
    static final String[] TOPICS = {"india", "business", "technology", "entertainment", "internet", "gaming"};
    private static final String[] PATHS = {
            "/rss/headlines/section/topic/NATION",
            "/rss/headlines/section/topic/BUSINESS",
            "/rss/headlines/section/topic/TECHNOLOGY",
            "/rss/headlines/section/topic/ENTERTAINMENT",
            "/rss/search?q=" + enc("internet OR \"social media\" OR online when:1d"),
            "/rss/search?q=" + enc("gaming OR \"video games\" OR esports when:1d"),
    };

    static final class Item {
        final String id, topic, title, source, glink;
        final long published;
        String url = "";
        /** From the article's own page, read by the TV (ArticlePage). */
        String image = "", text = "", description = "";

        Item(String id, String topic, String title, String source, long published, String glink) {
            this.id = id;
            this.topic = topic;
            this.title = title;
            this.source = source;
            this.published = published;
            this.glink = glink;
        }
    }

    static final class Sigs {
        final String ts, sig;

        Sigs(String ts, String sig) {
            this.ts = ts;
            this.sig = sig;
        }
    }

    static String feedUrl(String topic) {
        for (int i = 0; i < TOPICS.length; i++) {
            if (TOPICS[i].equals(topic)) return BASE + PATHS[i] + (PATHS[i].contains("?") ? "&" : "?") + LOCALE;
        }
        throw new IllegalArgumentException("topic " + topic);
    }

    static String articleUrl(String id) {
        return BASE + "/rss/articles/" + id + "?" + LOCALE;
    }

    private static final Pattern ITEM = Pattern.compile("<item\\b[\\s\\S]*?</item>", Pattern.CASE_INSENSITIVE);

    /** The feed's items that carry a Google article link; published is epoch seconds. */
    static List<Item> parseFeed(String xml, String topic) {
        List<Item> out = new ArrayList<>();
        if (xml == null) return out;
        Matcher m = ITEM.matcher(xml);
        while (m.find()) {
            String it = m.group(), glink = tag(it, "link"), source = tag(it, "source");
            int at = glink.indexOf("/articles/");
            if (at < 0) continue;
            String id = glink.substring(at + 10);
            int q = id.indexOf('?');
            if (q >= 0) id = id.substring(0, q);
            if (id.isEmpty()) continue;
            String title = tag(it, "title"), suffix = " - " + source;
            if (!source.isEmpty() && title.endsWith(suffix)) title = title.substring(0, title.length() - suffix.length());
            out.add(new Item(id, topic, title, source, epoch(tag(it, "pubDate")), glink));
        }
        return out;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + "\\b[^>]*>([\\s\\S]*?)</" + name + ">", Pattern.CASE_INSENSITIVE).matcher(xml);
        if (!m.find()) return "";
        String v = m.group(1);
        if (v.startsWith("<![CDATA[") && v.endsWith("]]>")) v = v.substring(9, v.length() - 3);
        return entities(v).trim();
    }

    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);");

    static String entities(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), r;
            if (e.charAt(0) == '#') {
                try {
                    int cp = e.charAt(1) == 'x' || e.charAt(1) == 'X' ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                    r = new String(Character.toChars(cp));
                } catch (IllegalArgumentException bad) {
                    r = m.group();
                }
            } else {
                switch (e.toLowerCase(Locale.ROOT)) {
                    case "amp": r = "&"; break;
                    case "lt": r = "<"; break;
                    case "gt": r = ">"; break;
                    case "quot": r = "\""; break;
                    case "apos": r = "'"; break;
                    case "nbsp": r = " "; break;
                    default: r = m.group();
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(r));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static long epoch(String rfc822) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            return f.parse(rfc822).getTime() / 1000;
        } catch (ParseException | NullPointerException e) {
            return System.currentTimeMillis() / 1000;
        }
    }

    private static final Pattern SIG = Pattern.compile("data-n-a-sg=\"([^\"]+)\""), TS = Pattern.compile("data-n-a-ts=\"([^\"]+)\"");

    /** The signature and timestamp on Google's article page that the decoder needs; null when they're missing. */
    static Sigs pageSigs(String html) {
        if (html == null) return null;
        Matcher s = SIG.matcher(html), t = TS.matcher(html);
        return s.find() && t.find() ? new Sigs(t.group(1), s.group(1)) : null;
    }

    /** The urlencoded batchexecute body that turns an article id into the publisher's URL. */
    static String decoderRequest(String id, String ts, String sig) {
        String inner = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,\"IN:en\",null,1,null,null,null,null,null,0,1],"
                + "\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],\"" + id + "\"," + ts + ",\"" + sig + "\"]";
        JSONArray call = new JSONArray().put("Fbv4je").put(inner).put(JSONObject.NULL).put("generic");
        return "f.req=" + enc(new JSONArray().put(new JSONArray().put(call)).toString());
    }

    /** The publisher's URL from a batchexecute reply; null when the reply isn't one. */
    static String parseDecoded(String reply) {
        if (reply == null) return null;
        int start = reply.indexOf("[["), end = reply.lastIndexOf("]]");
        if (start < 0 || end < start) return null;
        try {
            String url = new JSONArray(new JSONArray(reply.substring(start, end + 2)).getJSONArray(0).getString(2)).getString(1);
            return url.startsWith("http://") || url.startsWith("https://") ? url : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * New stories to send: each topic's top {@code perTopic}, minus known ids and repeated titles (the first topic keeps
     * one), taken a rank at a time across the topics so a busy topic can't crowd the others out of {@code max}.
     */
    static List<Item> fresh(List<List<Item>> lists, Set<String> known, int perTopic, int max) {
        Set<String> seen = new HashSet<>();
        List<List<Item>> kept = new ArrayList<>();
        for (List<Item> list : lists) {
            List<Item> k = new ArrayList<>();
            for (int i = 0; i < Math.min(perTopic, list.size()); i++) {
                Item it = list.get(i);
                String t = it.title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
                if (known.contains(it.id) || !seen.add(t)) continue;
                k.add(it);
            }
            kept.add(k);
        }
        List<Item> out = new ArrayList<>();
        for (int rank = 0; rank < perTopic; rank++) {
            for (List<Item> k : kept) {
                if (rank >= k.size()) continue;
                out.add(k.get(rank));
                if (out.size() == max) return out;
            }
        }
        return out;
    }

    /** The body for the Worker's POST /news/ingest. */
    static String ingestJson(List<Item> items) {
        JSONArray stories = new JSONArray();
        try {
            for (Item it : items) {
                stories.put(new JSONObject().put("id", it.id).put("topic", it.topic).put("title", it.title)
                        .put("source", it.source).put("published", it.published).put("glink", it.glink).put("url", it.url)
                        .put("image", it.image).put("text", it.text).put("description", it.description));
            }
            return new JSONObject().put("stories", stories).toString();
        } catch (JSONException e) {
            return "{\"stories\":[]}";
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
