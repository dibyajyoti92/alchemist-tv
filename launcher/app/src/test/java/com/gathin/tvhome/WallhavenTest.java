package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONException;
import org.junit.Test;

public class WallhavenTest {
    private static final long MB = 1024 * 1024;

    private static String row(String id, String resolution, String category, String purity, String path, long size) {
        return "{\"id\":\"" + id + "\",\"path\":\"" + path + "\",\"resolution\":\"" + resolution
                + "\",\"ratio\":\"1.78\",\"file_size\":" + size + ",\"file_type\":\"image/jpeg\",\"category\":\""
                + category + "\",\"purity\":\"" + purity + "\"}";
    }

    private static String good(String id) {
        return row(id, "3840x2160", "general", "sfw", "https://w.wallhaven.cc/full/" + id.substring(0, 2)
                + "/wallhaven-" + id + ".jpg", 2 * MB);
    }

    private static String body(String... rows) {
        return "{\"data\":[" + String.join(",", rows) + "],\"meta\":{\"seed\":\"Q0RhmP\"}}";
    }

    @Test
    public void keepsTheGoodRowAndDropsEveryBadOne() throws Exception {
        String host = "https://w.wallhaven.cc/full/ab/wallhaven-abcdef.jpg";
        List<Wallhaven.Wall> kept = Wallhaven.parse(body(
                good("nmxg7y"),
                row("aaaa01", "2560x1440", "general", "sfw", host, MB),          // wrong resolution
                row("aaaa02", "3840x2160", "anime", "sfw", host, MB),            // anime
                row("aaaa03", "3840x2160", "people", "sfw", host, MB),           // people
                row("aaaa04", "3840x2160", "general", "sketchy", host, MB),      // sketchy
                row("aaaa05", "3840x2160", "general", "nsfw", host, MB),         // nsfw
                row("../etc", "3840x2160", "general", "sfw", host, MB),          // unsafe id
                row("AB", "3840x2160", "general", "sfw", host, MB),              // short, upper-case id
                row("aaaa06", "3840x2160", "general", "sfw", "https://evil.example/w.jpg", MB),   // other host
                row("aaaa07", "3840x2160", "general", "sfw", "http://w.wallhaven.cc/full/x.jpg", MB),  // not https
                row("aaaa08", "3840x2160", "general", "sfw", host, 21 * MB),     // oversize
                "null"));
        assertEquals(1, kept.size());
        assertEquals("nmxg7y", kept.get(0).id);
        assertEquals("https://w.wallhaven.cc/full/nm/wallhaven-nmxg7y.jpg", kept.get(0).url);
    }

    @Test
    public void emptyDataIsAnEmptyList() throws Exception {
        assertTrue(Wallhaven.parse("{\"data\":[]}").isEmpty());
    }

    @Test
    public void malformedBodiesThrow() {
        for (String bad : new String[]{null, "", "[]", "{\"data\":{}}", "{\"error\":\"Unauthorized\"}",
                "<html>Cloudflare</html>", "{\"data\":[" + good("nmxg7y")}) {
            try {
                Wallhaven.parse(bad);
                fail("parsed: " + bad);
            } catch (JSONException expected) {
                // a broken answer aborts the sync, so nothing is deleted
            }
        }
    }

    @Test
    public void fileNamesRoundTripAndOthersAreIgnored() {
        assertEquals("wh-nmxg7y.jpg", Wallhaven.fileName("nmxg7y"));
        Set<String> ids = Wallhaven.cachedIds(new String[]{"wh-nmxg7y.jpg", "wh-nmxg7y.jpg.part", "wh-../x.jpg",
                "tm-79e5223a-fa43-4180-8698-24b80f77f314.jpg", "captions.txt", null});
        assertEquals(new HashSet<>(Arrays.asList("nmxg7y")), ids);
        assertTrue(Wallhaven.cachedIds(null).isEmpty());
    }

    @Test
    public void dueWhileFewerThanTenOrAfterSixHours() {
        long now = 1_800_000_000_000L, six = 6 * 3600_000L;
        assertTrue(Wallhaven.due(now, now, 9, six));
        assertFalse(Wallhaven.due(now, now - six + 1, 10, six));
        assertTrue(Wallhaven.due(now, now - six, 30, six));
    }

    @Test
    public void rollingCacheDownloadsTenThenDropsTheOldestBeyondThirty() {
        // 25 cached, the answer holds 12 new pictures plus two already cached ones.
        Set<String> cached = new HashSet<>();
        Map<String, Long> modified = new HashMap<>();
        for (int i = 0; i < 25; i++) {
            String id = String.format("old%03d", i);
            cached.add(id);
            modified.put(Wallhaven.fileName(id), 1_000L + i);
        }
        List<Wallhaven.Wall> found = new ArrayList<>();
        found.add(new Wallhaven.Wall("old003", "https://w.wallhaven.cc/a"));
        for (int i = 0; i < 12; i++) found.add(new Wallhaven.Wall(String.format("new%03d", i), "https://w.wallhaven.cc/" + i));
        found.add(new Wallhaven.Wall("new000", "https://w.wallhaven.cc/dup"));

        List<Wallhaven.Wall> download = Wallhaven.toDownload(found, cached, Wallhaven.MAX_DOWNLOADS);
        assertEquals(10, download.size());
        for (Wallhaven.Wall wall : download) assertTrue(wall.id.startsWith("new"));

        for (int i = 0; i < download.size(); i++) modified.put(Wallhaven.fileName(download.get(i).id), 5_000L + i);
        List<String> delete = Wallhaven.oldest(modified, Wallhaven.MAX_FILES);
        assertEquals(Arrays.asList("wh-old000.jpg", "wh-old001.jpg", "wh-old002.jpg", "wh-old003.jpg",
                "wh-old004.jpg"), delete);
        assertTrue(Wallhaven.oldest(modified, 40).isEmpty());
    }

    @Test
    public void captionLinesSayFromWallhaven() {
        assertEquals(Arrays.asList("wh-aaaa01.jpg\tfrom wallhaven", "wh-nmxg7y.jpg\tfrom wallhaven"),
                Wallhaven.captionLines(new HashSet<>(Arrays.asList("nmxg7y", "aaaa01"))));
    }

    @Test
    public void nsfwKindKeepsOnlyNsfwRows() throws Exception {
        String nsfw = row("ab12cd", "3840x2160", "general", "nsfw", "https://w.wallhaven.cc/full/ab/wallhaven-ab12cd.jpg", MB);
        List<Wallhaven.Wall> kept = Wallhaven.parse(body(good("nmxg7y"), nsfw), Wallhaven.Kind.NSFW);
        assertEquals(1, kept.size());
        assertEquals("ab12cd", kept.get(0).id);
        assertEquals(1, Wallhaven.parse(body(good("nmxg7y"), nsfw)).size());   // the SFW parse still drops it
        assertTrue(Wallhaven.Kind.NSFW.searchUrl().contains("purity=001"));
        assertTrue(Wallhaven.Kind.SFW.searchUrl().contains("purity=100"));
    }

    @Test
    public void nsfwModeFetchesSevenToThree() {
        assertEquals(10, Wallhaven.downloads(Wallhaven.Kind.SFW, false));
        assertEquals(0, Wallhaven.downloads(Wallhaven.Kind.NSFW, false));
        assertEquals(3, Wallhaven.downloads(Wallhaven.Kind.SFW, true));
        assertEquals(7, Wallhaven.downloads(Wallhaven.Kind.NSFW, true));
        // Kept sets of 70 NSFW and 30 SFW: the rotation settles at 70 % NSFW.
        assertEquals(70, Wallhaven.Kind.NSFW.maxFiles);
        assertEquals(30, Wallhaven.Kind.SFW.maxFiles);
    }

    @Test
    public void nsfwFilesHaveTheirOwnPrefix() {
        assertEquals("wn-ab12cd.jpg", Wallhaven.fileName(Wallhaven.Kind.NSFW, "ab12cd"));
        String[] names = {"wh-nmxg7y.jpg", "wn-ab12cd.jpg", "wn-zz99zz.jpg.part"};
        assertEquals(java.util.Collections.singleton("nmxg7y"), Wallhaven.cachedIds(names));
        assertEquals(java.util.Collections.singleton("ab12cd"), Wallhaven.cachedIds(names, Wallhaven.Kind.NSFW));
    }

    @Test
    public void switchOffFindsEveryNsfwFile() {
        String[] names = {"wh-nmxg7y.jpg", "wn-ab12cd.jpg", "wn-zz99zz.jpg.part", "tm-x.jpg", "captions.txt", null};
        assertEquals(java.util.Arrays.asList("wn-ab12cd.jpg", "wn-zz99zz.jpg.part"), Wallhaven.nsfwFiles(names));
        assertTrue(Wallhaven.nsfwFiles(null).isEmpty());
    }

    @Test
    public void fetchNowIsADoubleBatch() {
        assertEquals(20, Wallhaven.fetchNowDownloads(Wallhaven.Kind.SFW, false));
        assertEquals(6, Wallhaven.fetchNowDownloads(Wallhaven.Kind.SFW, true));
        assertEquals(14, Wallhaven.fetchNowDownloads(Wallhaven.Kind.NSFW, true));
        assertEquals(0, Wallhaven.fetchNowDownloads(Wallhaven.Kind.NSFW, false));
    }

    @Test
    public void toplistAndFavouritePages() {
        String top = Wallhaven.Kind.SFW.searchUrl(Wallhaven.TOPLIST, 7);
        assertTrue(top.contains("sorting=toplist&topRange=1y&page=7"));
        assertTrue(top.contains("purity=100") && top.contains("resolutions=3840x2160") && top.contains("ratios=16x9"));
        assertTrue(Wallhaven.Kind.NSFW.searchUrl(Wallhaven.FAVORITES, 0).endsWith("sorting=favorites&page=1"));
        assertEquals(95, Wallhaven.lastPage("{\"data\":[],\"meta\":{\"last_page\":95}}"));
        assertEquals(1, Wallhaven.lastPage("{"));
    }

    @Test
    public void seenPicturesGoFirst() {
        java.util.Map<String, Long> modified = new java.util.HashMap<>();
        modified.put("wh-old1.jpg", 1L);
        modified.put("wh-old2.jpg", 2L);
        modified.put("wh-new1.jpg", 9L);
        java.util.Set<String> seen = new java.util.HashSet<>(java.util.Arrays.asList("wh-new1.jpg"));
        assertEquals(java.util.Arrays.asList("wh-new1.jpg"), Wallhaven.evict(modified, seen, 2));
        assertEquals(java.util.Arrays.asList("wh-new1.jpg", "wh-old1.jpg"), Wallhaven.evict(modified, seen, 1));
    }
}
