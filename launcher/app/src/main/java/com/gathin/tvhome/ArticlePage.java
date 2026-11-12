package com.gathin.tvhome;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the TV reads from a news article's own page (Alchemist fork): its picture, its description and its text, sent
 * with the story so the Worker can summarise sites that block Cloudflare. Same rules as the Worker's extractPage.
 */
final class ArticlePage {
    static final int MAX_WORDS = 700;
    final String image, description, text;

    private ArticlePage(String image, String description, String text) {
        this.image = image;
        this.description = description;
        this.text = text;
    }

    private static final Pattern CODE = Pattern.compile("<script\\b[\\s\\S]*?</script>|<style\\b[\\s\\S]*?</style>", Pattern.CASE_INSENSITIVE),
            ARTICLE = Pattern.compile("<article\\b[\\s\\S]*?</article>", Pattern.CASE_INSENSITIVE),
            PARA = Pattern.compile("<p\\b[^>]*>([\\s\\S]*?)</p>", Pattern.CASE_INSENSITIVE),
            TAG = Pattern.compile("<[^>]+>"), SPACE = Pattern.compile("\\s+");

    /** {@code base} is the page's own address, for a picture given as a relative link. */
    static ArticlePage extract(String html, String base) {
        if (html == null) return new ArticlePage("", "", "");
        html = CODE.matcher(html).replaceAll("");
        Matcher art = ARTICLE.matcher(html);
        String scope = art.find() ? art.group() : html;
        List<String> words = new ArrayList<>();
        Matcher p = PARA.matcher(scope);
        while (p.find() && words.size() < MAX_WORDS) {
            String para = SPACE.matcher(GoogleNews.entities(TAG.matcher(p.group(1)).replaceAll(" "))).replaceAll(" ").trim();
            for (String w : para.split(" ")) {
                if (w.isEmpty()) continue;
                words.add(w);
                if (words.size() == MAX_WORDS) break;
            }
        }
        String image = meta(html, "og:image");
        return new ArticlePage(image.isEmpty() ? "" : absolute(image, base), meta(html, "og:description"), String.join(" ", words));
    }

    private static String meta(String html, String prop) {
        Matcher a = Pattern.compile("<meta[^>]+(?:property|name)=[\"']" + prop + "[\"'][^>]*content=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        if (a.find()) return GoogleNews.entities(a.group(1)).trim();
        Matcher b = Pattern.compile("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']" + prop + "[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        return b.find() ? GoogleNews.entities(b.group(1)).trim() : "";
    }

    /** A full http(s) link, resolved against the page; "" for anything else (data: and the like). */
    private static String absolute(String src, String base) {
        try {
            URI u = base == null || base.isEmpty() ? new URI(src) : new URI(base).resolve(src);
            String s = u.getScheme();
            return "http".equalsIgnoreCase(s) || "https".equalsIgnoreCase(s) ? u.toString() : "";
        } catch (Exception e) {
            return "";
        }
    }
}
