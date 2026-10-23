package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

public class WallpaperCaptionsTest {

    @Test
    public void readsFilenameTabName() {
        Map<String, String> names = WallpaperCaptions.parse(Arrays.asList(
                "001.jpg\tRed Spider Nebula · Hubble",
                "002.jpg\t  Falcon 9 at sunset  "));
        assertEquals("Red Spider Nebula · Hubble", names.get("001.jpg"));
        assertEquals("Falcon 9 at sunset", names.get("002.jpg"));
    }

    @Test
    public void skipsCommentsBlankAndMalformedLines() {
        Map<String, String> names = WallpaperCaptions.parse(Arrays.asList(
                "# captions for the collection", "", "   ", "no-tab-here.jpg Dusk", "\tno file", "003.jpg\t", null));
        assertTrue(names.isEmpty());
    }

    @Test
    public void cutsVeryLongNames() {
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 30; i++) longName.append("word ");
        Map<String, String> names = WallpaperCaptions.parse(Arrays.asList("004.jpg\t" + longName));
        assertTrue(names.get("004.jpg").length() <= WallpaperCaptions.MAX_LENGTH);
    }

    @Test
    public void laterLineWinsForTheSameFile() {
        Map<String, String> names = WallpaperCaptions.parse(Arrays.asList("005.jpg\tOld", "005.jpg\tNew"));
        assertEquals("New", names.get("005.jpg"));
        assertFalse(names.containsKey("006.jpg"));
    }

    @Test
    public void missingFolderHasNoNames() {
        assertTrue(WallpaperCaptions.read(null).isEmpty());
    }

    @Test
    public void mergeKeepsThemeLinesAndPresentFeedLinesAndAddsFresh() {
        List<String> existing = Arrays.asList(
                "001.jpg\tDusk",
                "tm-a.jpg\tfrom the tastemaker · Old title",
                "tm-gone.jpg\tfrom the tastemaker",
                "wh-gone1.jpg\tfrom wallhaven",
                "wh-kept1.jpg\tfrom wallhaven");
        List<String> fresh = Arrays.asList("wh-kept1.jpg\tfrom wallhaven", "wh-new01.jpg\tfrom wallhaven");
        Set<String> present = new HashSet<>(Arrays.asList("001.jpg", "tm-a.jpg", "wh-kept1.jpg", "wh-new01.jpg"));
        assertEquals(Arrays.asList(
                "001.jpg\tDusk",
                "tm-a.jpg\tfrom the tastemaker · Old title",
                "wh-kept1.jpg\tfrom wallhaven",
                "wh-new01.jpg\tfrom wallhaven"), WallpaperCaptions.merge(existing, fresh, present));
        assertEquals("from wallhaven", WallpaperCaptions.parse(WallpaperCaptions.merge(existing, fresh, present))
                .get("wh-new01.jpg"));
    }

    @Test
    public void deletedNsfwPicturesLoseTheirCaptions() {
        java.util.List<String> merged = WallpaperCaptions.merge(
                java.util.Arrays.asList("wn-ab12cd.jpg\tfrom wallhaven", "dusk.jpg\tDusk"),
                java.util.Collections.<String>emptyList(), new java.util.HashSet<>(java.util.Arrays.asList("dusk.jpg")));
        assertEquals(java.util.Arrays.asList("dusk.jpg\tDusk"), merged);
    }
}
