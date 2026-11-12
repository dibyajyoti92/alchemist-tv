package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ArticlePageTest {
    @Test public void readsOgTagsInEitherOrderAndPrefersArticleParagraphs() {
        ArticlePage p = ArticlePage.extract("<head><meta content=\"https://i/1.jpg\" property=\"og:image\">"
                + "<meta property=\"og:description\" content=\"Short &amp; sweet\"></head><body><script>var p='<p>no</p>'</script>"
                + "<article><p>One</p><p>Two &amp; <b>three</b></p></article><p>footer</p></body>", "https://x.com/a");
        assertEquals("https://i/1.jpg", p.image);
        assertEquals("Short & sweet", p.description);
        assertEquals("One Two & three", p.text);
    }

    @Test public void usesEveryParagraphWithoutAnArticle() {
        assertEquals("a b c", ArticlePage.extract("<p>a</p><div><p class=\"x\">b c</p></div>", "https://x.com/").text);
    }

    @Test public void resolvesRelativePicturesAndDropsOthers() {
        assertEquals("https://www.who.int/images/a.jpg",
                ArticlePage.extract("<meta property=\"og:image\" content=\"/images/a.jpg\">", "https://www.who.int/news/1").image);
        assertEquals("https://cdn.x/b.png", ArticlePage.extract("<meta property=\"og:image\" content=\"//cdn.x/b.png\">", "https://y.com/a").image);
        assertEquals("", ArticlePage.extract("<meta property=\"og:image\" content=\"data:image/png;base64,AA\">", "https://y.com/a").image);
    }

    @Test public void capsTheTextAt700Words() {
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 900; i++) words.append("word ");
        String text = ArticlePage.extract("<article><p>" + words + "</p></article>", "https://x.com/").text;
        assertEquals(700, text.split(" ").length);
    }

    @Test public void emptyOrNullPageIsEmpty() {
        ArticlePage p = ArticlePage.extract(null, null);
        assertEquals("", p.image + p.description + p.text);
    }
}
