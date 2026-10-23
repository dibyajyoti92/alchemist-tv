package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class TastemakerImageTest {
    @Test public void sampleKeepsShortSideAtLeast1080() {
        assertEquals(1, TastemakerImage.sampleSize(2944, 1648, 1080));
        assertEquals(2, TastemakerImage.sampleSize(5888, 3296, 1080));
        assertEquals(1, TastemakerImage.sampleSize(1232, 928, 1080));
    }

    @Test public void cropsWideImagesAtTheSides() {
        assertArrayEquals(new int[]{7, 0, 2930, 1648}, TastemakerImage.crop169(2944, 1648));
    }

    @Test public void cropsTallerImagesTopAndBottom() {
        assertArrayEquals(new int[]{0, 117, 1232, 693}, TastemakerImage.crop169(1232, 928));
    }

    @Test public void exact169IsUntouched() {
        assertArrayEquals(new int[]{0, 0, 1920, 1080}, TastemakerImage.crop169(1920, 1080));
    }
}
