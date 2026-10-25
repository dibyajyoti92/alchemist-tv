package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class WallpaperSourcesTest {
    private static final String TM = "tm-79e5223a-fa43-4180-8698-24b80f77f314.jpg";
    private static final String WH = "wh-nmxg7y.jpg";

    private static List<File> files(String... names) {
        List<File> list = new ArrayList<>();
        for (String name : names) list.add(new File("/w/" + name));
        return list;
    }

    private static List<String> names(List<File> list) {
        List<String> out = new ArrayList<>();
        for (File file : list) out.add(file.getName());
        return out;
    }

    @Test
    public void acceptsEachFeedsPrefix() {
        assertTrue(WallpaperSources.accepts(TM, WallpaperSources.TASTEMAKER));
        assertFalse(WallpaperSources.accepts(WH, WallpaperSources.TASTEMAKER));
        assertTrue(WallpaperSources.accepts(WH, WallpaperSources.WALLHAVEN));
        assertFalse(WallpaperSources.accepts(TM, WallpaperSources.WALLHAVEN));
        assertTrue(WallpaperSources.accepts(TM, WallpaperSources.BOTH));
        assertTrue(WallpaperSources.accepts(WH, WallpaperSources.BOTH));
        for (String source : new String[]{WallpaperSources.TASTEMAKER, WallpaperSources.WALLHAVEN,
                WallpaperSources.BOTH}) {
            assertFalse(WallpaperSources.accepts("wallpaper.jpg", source));
        }
        assertTrue(WallpaperSources.accepts(WH, "garbage"));   // an unknown source plays both
    }

    @Test
    public void validNamesOnly() {
        assertTrue(WallpaperSources.valid("both"));
        assertFalse(WallpaperSources.valid("Both"));
        assertFalse(WallpaperSources.valid(null));
    }

    @Test
    public void filterKeepsTheChosenFeed() {
        List<File> all = files("001.jpg", TM, WH);
        assertEquals(Arrays.asList(TM), names(WallpaperSources.filter(all, null, WallpaperSources.TASTEMAKER)));
        assertEquals(Arrays.asList(WH), names(WallpaperSources.filter(all, null, WallpaperSources.WALLHAVEN)));
        assertEquals(Arrays.asList(TM, WH), names(WallpaperSources.filter(all, null, WallpaperSources.BOTH)));
    }

    @Test
    public void themePicturesStandInOnlyWhileTheFeedIsEmpty() {
        File single = new File("/theme/wallpaper.jpg");
        assertEquals(Arrays.asList("001.jpg"),
                names(WallpaperSources.filter(files("001.jpg", TM), single, WallpaperSources.WALLHAVEN)));
        assertEquals(Arrays.asList("wallpaper.jpg"),
                names(WallpaperSources.filter(files(TM), single, WallpaperSources.WALLHAVEN)));
        assertEquals(Arrays.asList(TM), names(WallpaperSources.filter(files(TM), null, WallpaperSources.WALLHAVEN)));
        // A theme with no synced files rotates exactly as before, whatever the source.
        assertEquals(Arrays.asList("001.jpg", "002.jpg"),
                names(WallpaperSources.filter(files("001.jpg", "002.jpg"), single, WallpaperSources.BOTH)));
    }

    @Test
    public void nsfwPicturesPlayOnlyWithTheModeOn() {
        String wn = "wn-ab12cd.jpg";
        assertFalse(WallpaperSources.accepts(wn, WallpaperSources.BOTH, false));
        assertTrue(WallpaperSources.accepts(wn, WallpaperSources.BOTH, true));
        assertTrue(WallpaperSources.accepts(wn, WallpaperSources.WALLHAVEN, true));
        assertFalse(WallpaperSources.accepts(wn, WallpaperSources.TASTEMAKER, true));
        // Off: never shown, not even as the last-resort fallback.
        assertEquals(Arrays.asList(TM, WH), names(WallpaperSources.filter(files(TM, WH, wn), null, WallpaperSources.BOTH, false)));
        assertEquals(Arrays.asList(TM), names(WallpaperSources.filter(files(TM, wn), null, WallpaperSources.TASTEMAKER, false)));
        assertTrue(WallpaperSources.filter(files(wn), null, WallpaperSources.BOTH, false).isEmpty());
        assertEquals(Arrays.asList(TM, WH, wn), names(WallpaperSources.filter(files(TM, WH, wn), null, WallpaperSources.BOTH, true)));
    }

    private static final String SP = "sp-netflix-tv-66732.jpg";

    @Test
    public void contentPlaysOnlyCards() {
        assertTrue(WallpaperSources.accepts(SP, WallpaperSources.CONTENT, false));
        assertFalse(WallpaperSources.accepts(WH, WallpaperSources.CONTENT, false));
        assertFalse(WallpaperSources.accepts(TM, WallpaperSources.CONTENT, false));
        assertFalse(WallpaperSources.accepts(SP, WallpaperSources.BOTH, false));
        assertFalse(WallpaperSources.accepts(SP, WallpaperSources.WALLHAVEN, true));
        assertEquals(Arrays.asList(SP), names(WallpaperSources.filter(files(TM, SP, WH), null, WallpaperSources.CONTENT)));
    }

    @Test
    public void cardsNeverStandInForTheme() {
        // Under another source sp- files are synced, so they never count as the theme's own pictures.
        assertEquals(Arrays.asList("001.jpg"),
                names(WallpaperSources.filter(files("001.jpg", SP), null, WallpaperSources.WALLHAVEN)));
    }

    @Test
    public void contentWithNoCardsFallsBackToFeeds() {
        File single = new File("/theme/wallpaper.jpg");
        assertEquals(Arrays.asList(TM, WH),
                names(WallpaperSources.filter(files("001.jpg", TM, WH), single, WallpaperSources.CONTENT)));
    }

    @Test
    public void nsfwNeverPlaysUnderContent() {
        String wn = "wn-abc123.jpg";
        assertFalse(WallpaperSources.accepts(wn, WallpaperSources.CONTENT, true));
        assertEquals(Arrays.asList(TM, WH),
                names(WallpaperSources.filter(files(TM, WH, wn), null, WallpaperSources.CONTENT, true)));
    }

    @Test
    public void cardsListsOnlySpFiles() {
        assertEquals(Arrays.asList(SP), names(WallpaperSources.cards(files(TM, SP, WH, "001.jpg"))));
    }

    @Test
    public void contentIsValid() {
        assertTrue(WallpaperSources.valid(WallpaperSources.CONTENT));
        assertTrue(WallpaperSources.wantsTastemaker(WallpaperSources.CONTENT));
        assertTrue(WallpaperSources.wantsWallhaven(WallpaperSources.CONTENT));
    }
}
