package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.json.JSONException;
import org.junit.Test;

public class TastemakerPiecesTest {
    private static final String ID = "79e5223a-fa43-4180-8698-24b80f77f314";
    private static final String ID2 = "11111111-2222-3333-4444-555555555555";

    private static String row(String id, String kind, int w, int h) {
        return "{\"id\":" + (id == null ? "null" : "\"" + id + "\"") + ",\"title\":\"t\",\"kind\":\"" + kind
                + "\",\"width\":" + w + ",\"height\":" + h + ",\"original_url\":\"/media/a.png\"}";
    }

    private static TastemakerPieces.Piece piece(int n) {
        String id = String.format("%08d-0000-0000-0000-000000000000", n);
        return new TastemakerPieces.Piece(id, "t" + n, "https://alchemistinc.in/" + n, 2944, 1648);
    }

    private static List<TastemakerPieces.Piece> pieces(int count) {
        List<TastemakerPieces.Piece> list = new ArrayList<>();
        for (int i = 0; i < count; i++) list.add(piece(i));
        return list;
    }

    private static Set<String> idsOf(List<TastemakerPieces.Piece> list, int from, int to) {
        Set<String> ids = new HashSet<>();
        for (int i = from; i < to; i++) ids.add(list.get(i).id);
        return ids;
    }

    @Test
    public void keepsLandscapeImagesOnly() throws Exception {
        String json = "[" + row(ID, "image", 2944, 1648) + "," + row(ID2, "image", 928, 1232) + ","
                + row("aaaaaaaa-0000-0000-0000-000000000001", "image", 1000, 1000) + ","
                + row("aaaaaaaa-0000-0000-0000-000000000002", "video", 1920, 1080) + "]";
        List<TastemakerPieces.Piece> kept = TastemakerPieces.parse(json);
        assertEquals(1, kept.size());
        assertEquals(ID, kept.get(0).id);
        assertEquals("https://alchemistinc.in/media/a.png", kept.get(0).url);
        assertEquals(2944, kept.get(0).width);
    }

    @Test
    public void dropsUnsafeOrMissingIds() throws Exception {
        String json = "[" + row("../etc", "image", 2944, 1648) + "," + row(null, "image", 2944, 1648) + ","
                + "{\"kind\":\"image\",\"width\":2944,\"height\":1648,\"original_url\":\"/a.png\"},"
                + row(ID, "image", 2944, 1648) + "]";
        List<TastemakerPieces.Piece> kept = TastemakerPieces.parse(json);
        assertEquals(1, kept.size());
        assertEquals(ID, kept.get(0).id);
    }

    @Test
    public void skipsMalformedElementsAndEmptyUrls() throws Exception {
        String noUrl = "{\"id\":\"" + ID2 + "\",\"kind\":\"image\",\"width\":2944,\"height\":1648,\"original_url\":\"\"}";
        List<TastemakerPieces.Piece> kept = TastemakerPieces.parse("[7,null," + noUrl + "," + row(ID, "image", 2944, 1648) + "]");
        assertEquals(1, kept.size());
        assertEquals(ID, kept.get(0).id);
    }

    @Test
    public void missingTitleBecomesEmpty() throws Exception {
        String json = "[{\"id\":\"" + ID + "\",\"kind\":\"image\",\"width\":2944,\"height\":1648,\"original_url\":\"/a.png\"}]";
        assertEquals("", TastemakerPieces.parse(json).get(0).title);
    }

    @Test
    public void makesUrlsAbsolute() {
        assertEquals("https://alchemistinc.in/media/tastemaker/a.png", TastemakerPieces.absoluteUrl("/media/tastemaker/a.png"));
        assertEquals("https://x/y", TastemakerPieces.absoluteUrl("https://x/y"));
    }

    @Test
    public void malformedJsonThrows() {
        for (String body : new String[] {"{", "<html>502 Bad Gateway</html>", "{}", null}) {
            try {
                TastemakerPieces.parse(body);
                fail("expected JSONException for " + body);
            } catch (JSONException expected) {
                // a bad body must abort the sync, not look like an empty gallery
            }
        }
    }

    @Test
    public void emptyArrayGivesEmptyList() throws Exception {
        assertTrue(TastemakerPieces.parse("[]").isEmpty());
    }

    @Test
    public void jsonNullStringsAreTreatedAsMissing() throws Exception {
        String nullTitle = "{\"id\":\"" + ID + "\",\"title\":null,\"kind\":\"image\",\"width\":2944,\"height\":1648,\"original_url\":\"/a.png\"}";
        String nullUrl = "{\"id\":\"" + ID2 + "\",\"title\":\"t\",\"kind\":\"image\",\"width\":2944,\"height\":1648,\"original_url\":null}";
        List<TastemakerPieces.Piece> kept = TastemakerPieces.parse("[" + nullTitle + "," + nullUrl + "]");
        assertEquals(1, kept.size());
        assertEquals("", kept.get(0).title);
    }

    @Test
    public void cachedIdsIgnorePartAndOtherFiles() {
        Set<String> ids = TastemakerPieces.cachedIds(new String[] {
                "tm-" + ID + ".jpg", "tm-" + ID2 + ".jpg.part", "captions.txt", "dusk.jpg"});
        assertEquals(Collections.singleton(ID), ids);
    }

    @Test
    public void diffDownloadsNewestFirstUpToCap() {
        List<TastemakerPieces.Piece> live = pieces(12);
        TastemakerPieces.Diff diff = TastemakerPieces.diff(live, Collections.<String>emptySet(), 10, 100);
        assertEquals(live.subList(0, 10), diff.download);
        assertTrue(diff.capped);
        assertTrue(diff.delete.isEmpty());
    }

    @Test
    public void diffNotCappedWhenEverythingFits() {
        TastemakerPieces.Diff diff = TastemakerPieces.diff(pieces(10), Collections.<String>emptySet(), 10, 100);
        assertEquals(10, diff.download.size());
        assertEquals(false, diff.capped);
    }

    @Test
    public void diffDeletesPiecesNoLongerLive() {
        List<TastemakerPieces.Piece> live = Arrays.asList(piece(2));
        Set<String> cached = new HashSet<>(Arrays.asList(piece(1).id, piece(2).id));
        TastemakerPieces.Diff diff = TastemakerPieces.diff(live, cached, 10, 100);
        assertEquals(Arrays.asList(piece(1).id), diff.delete);
        assertTrue(diff.download.isEmpty());
    }

    @Test
    public void diffDropsOldestOverFileLimit() {
        List<TastemakerPieces.Piece> live = pieces(105);
        TastemakerPieces.Diff diff = TastemakerPieces.diff(live, idsOf(live, 5, 105), 10, 100);
        assertEquals(live.subList(0, 5), diff.download);
        assertEquals(idsOf(live, 100, 105), new HashSet<>(diff.delete));
        assertEquals(5, diff.delete.size());
        assertEquals(false, diff.capped);
    }

    @Test
    public void captionLinesAreOneLineEach() {
        TastemakerPieces.Piece p = new TastemakerPieces.Piece(ID, "night\tswimmers\n2", "u", 2944, 1648);
        assertEquals(Arrays.asList("tm-" + ID + ".jpg\tfrom the tastemaker · night swimmers 2"),
                TastemakerPieces.captionLines(Arrays.asList(p)));
    }

    @Test
    public void captionLineWithoutTitleHasNoDot() {
        TastemakerPieces.Piece p = new TastemakerPieces.Piece(ID, "  ", "u", 2944, 1648);
        assertEquals(Arrays.asList("tm-" + ID + ".jpg\tfrom the tastemaker"),
                TastemakerPieces.captionLines(Arrays.asList(p)));
    }
}
