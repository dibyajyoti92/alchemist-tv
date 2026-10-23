package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

public class DarkBannerTest {
    private static final int WHITE = 0xFFFFFFFF, BLACK = 0xFF000000, RED = 0xFFE50914, BLUE = 0xFF0F79F5;

    /** A 9x5 white card with a red box (x 2..6, y 1..3) holding a white dot at its centre and a black text pixel. */
    private static int[] card() {
        int[] px = new int[9 * 5];
        Arrays.fill(px, WHITE);
        for (int y = 1; y <= 3; y++) for (int x = 2; x <= 6; x++) px[y * 9 + x] = RED;
        px[2 * 9 + 4] = WHITE;   // play triangle, enclosed by red
        px[4 * 9 + 8 - 1] = BLACK;   // text on the card
        return px;
    }

    @Test
    public void whiteCardIsDetected() {
        assertTrue(DarkBanner.lightCard(card(), 9, 5));
        int[] blue = new int[9 * 5];
        Arrays.fill(blue, BLUE);
        assertFalse(DarkBanner.lightCard(blue, 9, 5));   // Prime Video's blue card stays as it is
    }

    @Test
    public void cardTurnsDarkTextWhiteBrandColourKept() {
        int[] px = card();
        DarkBanner.darken(px, 9, 5);
        assertEquals(DarkBanner.CARD, px[0]);
        assertEquals(WHITE, px[4 * 9 + 7]);
        int red = px[1 * 9 + 2];   // the brand colour, within a few shades
        assertTrue(Math.abs(((red >> 16) & 0xFF) - 0xE5) <= 12 && Math.abs((red & 0xFF) - 0x14) <= 12
                && ((red >> 8) & 0xFF) <= 0x10);
    }

    @Test
    public void whiteInsideTheLogoStaysWhite() {
        int[] px = card();
        DarkBanner.darken(px, 9, 5);
        assertEquals(WHITE, px[2 * 9 + 4]);
    }

    @Test
    public void antiAliasedRedEdgeBlendsOntoTheDarkCard() {
        int pink = 0xFFF28489;   // red half-blended with white
        int out = DarkBanner.pixel(pink);
        int r = (out >> 16) & 0xFF, g = (out >> 8) & 0xFF;
        assertTrue("stays reddish", r > g + 40);
        assertTrue("darker than the white-card blend", r < 0xF2);
    }
}
