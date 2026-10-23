package com.gathin.tvhome;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.ArrayDeque;

/**
 * dark_banners (Alchemist fork): an app's light banner card (Netflix's and YouTube's are white) redrawn dark,
 * as the apps' own dark modes look. The white card behind the logo becomes near-black, dark text becomes white,
 * and brand colours keep their colour with their anti-aliased edges re-blended onto the dark card. White shapes
 * held by a brand colour (YouTube's play triangle in its red box) stay white; white held by dark text (the holes
 * of o, b, e) goes dark with the card. Banners that are already dark or colourful are left alone. The pixel rules
 * are tested on the JVM.
 */
final class DarkBanner {
    /** The dark card, close to the streaming apps' own dark grey. */
    static final int CARD = 0xFF141414;
    private static final int CARD_V = 0x14;
    /** A pixel whose lowest channel is above this is "light" (white or nearly). */
    private static final int LIGHT = 200;

    private DarkBanner() { }

    /** True when at least 70 % of the banner's edge is light and opaque: a white card dark mode should flip. */
    static boolean lightCard(int[] px, int w, int h) {
        if (w < 2 || h < 2) return false;
        int light = 0, total = 0;
        for (int x = 0; x < w; x++) {
            light += isLight(px[x]) ? 1 : 0;
            light += isLight(px[(h - 1) * w + x]) ? 1 : 0;
            total += 2;
        }
        for (int y = 1; y < h - 1; y++) {
            light += isLight(px[y * w]) ? 1 : 0;
            light += isLight(px[y * w + w - 1]) ? 1 : 0;
            total += 2;
        }
        return light * 10 >= total * 7;
    }

    /** Redraws a light card dark, in place. */
    static void darken(int[] px, int w, int h) {
        boolean[] card = cardRegion(px, w, h);
        boolean[] keep = colourHeldWhite(px, w, h, card);
        for (int i = 0; i < px.length; i++) {
            if (!keep[i]) px[i] = pixel(px[i]);
        }
    }

    /**
     * Light pixels not on the card, grouped into enclosed shapes; a shape stays white when most of the pixels
     * around it are a brand colour (chroma over 80), not dark neutral text.
     */
    private static boolean[] colourHeldWhite(int[] px, int w, int h, boolean[] card) {
        boolean[] keep = new boolean[px.length], seen = card.clone();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        java.util.List<Integer> shape = new java.util.ArrayList<>();
        for (int start = 0; start < px.length; start++) {
            if (seen[start] || !isLight(px[start])) continue;
            shape.clear();
            int colourful = 0, around = 0;
            seen[start] = true;
            queue.add(start);
            while (!queue.isEmpty()) {
                int i = queue.poll(), x = i % w, y = i / w;
                shape.add(i);
                int[] next = {x > 0 ? i - 1 : -1, x < w - 1 ? i + 1 : -1, y > 0 ? i - w : -1, y < h - 1 ? i + w : -1};
                for (int n : next) {
                    if (n < 0) continue;
                    if (isLight(px[n])) {
                        if (!seen[n]) {
                            seen[n] = true;
                            queue.add(n);
                        }
                    } else {
                        around++;
                        if (chroma(px[n]) > 80) colourful++;
                    }
                }
            }
            if (colourful * 2 > around) for (int i : shape) keep[i] = true;
        }
        return keep;
    }

    private static int chroma(int argb) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
    }

    /**
     * One pixel of the card: seen as colour c over white with coverage a (a = 1 - lowest channel), so its
     * anti-aliased edge keeps its shape; dark neutral c (text) turns white; then c is laid over the dark card.
     */
    static int pixel(int argb) {
        int alpha = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        int min = Math.min(r, Math.min(g, b)), max = Math.max(r, Math.max(g, b));
        if (max - min < 30) {
            // Neutral (grey text and its edges): lightness flipped, text as dark as #3C or darker turns full white.
            double t = Math.max(0, Math.min(1, (255 - (r + g + b) / 3.0) / (255 - 60)));
            int v = (int) Math.round(CARD_V + t * (255 - CARD_V));
            return (alpha << 24) | (v << 16) | (v << 8) | v;
        }
        double a = 1 - min / 255.0;
        if (a < 0.02) return (alpha << 24) | (CARD & 0xFFFFFF);
        double cr = unblend(r, a), cg = unblend(g, a), cb = unblend(b, a);
        double hi = Math.max(cr, Math.max(cg, cb)), lo = Math.min(cr, Math.min(cg, cb));
        if (hi - lo < 60 && (cr + cg + cb) / 3 < 110) cr = cg = cb = 255;
        return (alpha << 24) | (over(cr, a) << 16) | (over(cg, a) << 8) | over(cb, a);
    }

    private static double unblend(int channel, double a) {
        return Math.max(0, Math.min(255, (channel - (1 - a) * 255) / a));
    }

    private static int over(double c, double a) {
        return (int) Math.round(a * c + (1 - a) * CARD_V);
    }

    private static boolean isLight(int argb) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return (argb >>> 24) > 200 && Math.min(r, Math.min(g, b)) > LIGHT;
    }

    /** The light pixels reachable from the edge through light pixels: the card around the logo. */
    private static boolean[] cardRegion(int[] px, int w, int h) {
        boolean[] seen = new boolean[px.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int x = 0; x < w; x++) {
            seed(px, seen, queue, x);
            seed(px, seen, queue, (h - 1) * w + x);
        }
        for (int y = 0; y < h; y++) {
            seed(px, seen, queue, y * w);
            seed(px, seen, queue, y * w + w - 1);
        }
        while (!queue.isEmpty()) {
            int i = queue.poll(), x = i % w, y = i / w;
            if (x > 0) seed(px, seen, queue, i - 1);
            if (x < w - 1) seed(px, seen, queue, i + 1);
            if (y > 0) seed(px, seen, queue, i - w);
            if (y < h - 1) seed(px, seen, queue, i + w);
        }
        return seen;
    }

    private static void seed(int[] px, boolean[] seen, ArrayDeque<Integer> queue, int i) {
        if (!seen[i] && isLight(px[i])) {
            seen[i] = true;
            queue.add(i);
        }
    }

    /** The banner dark when it is a light card, else the banner itself. Drawn at most 640 px wide. */
    static Drawable apply(Resources res, Drawable banner) {
        int iw = banner.getIntrinsicWidth(), ih = banner.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return banner;
        float scale = Math.min(1f, 640f / iw);
        int w = Math.max(2, Math.round(iw * scale)), h = Math.max(2, Math.round(ih * scale));
        try {
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            banner.setBounds(0, 0, w, h);
            banner.draw(canvas);
            int[] px = new int[w * h];
            bitmap.getPixels(px, 0, w, 0, 0, w, h);
            if (!lightCard(px, w, h)) {
                bitmap.recycle();
                return banner;
            }
            darken(px, w, h);
            bitmap.setPixels(px, 0, w, 0, 0, w, h);
            return new BitmapDrawable(res, bitmap);
        } catch (RuntimeException | OutOfMemoryError e) {
            return banner;   // keep the app's own banner rather than lose the tile
        }
    }
}
