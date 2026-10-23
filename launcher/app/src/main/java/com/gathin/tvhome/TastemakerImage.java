package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * Turns a downloaded gallery picture into the 1920x1080 JPEG the wallpaper rotation shows. The two
 * math methods are pure so they can be unit tested on the JVM; {@link #write} needs Android.
 */
final class TastemakerImage {
    private TastemakerImage() { }

    private static final int OUT_W = 1920;
    private static final int OUT_H = 1080;

    /** The largest power-of-two sample size that keeps the short side at least {@code minShortSide}. */
    static int sampleSize(int width, int height, int minShortSide) {
        int shortSide = Math.min(width, height);
        int sample = 1;
        while (shortSide / (sample * 2) >= minShortSide) sample *= 2;
        return sample;
    }

    /** {x, y, w, h} of the centred 16:9 rectangle: wide pictures lose the sides, tall ones top and bottom. */
    static int[] crop169(int width, int height) {
        if ((long) width * 9 > (long) height * 16) {
            int w = (int) Math.round(height * 16 / 9.0);
            return new int[]{(width - w) / 2, 0, w, height};
        }
        int h = (int) Math.round(width * 9 / 16.0);
        return new int[]{0, (height - h) / 2, width, h};
    }

    /** Writes {@code target} (JPEG q85, 1920x1080) from {@code source}; false, nothing left behind, on failure. */
    static boolean write(File source, File target) {
        File part = new File(target.getPath() + ".part");
        Bitmap decoded = null, cropped = null, scaled = null;
        boolean ok = false;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(source.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, OUT_H);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            decoded = BitmapFactory.decodeFile(source.getPath(), opts);
            if (decoded == null) return false;

            int[] c = crop169(decoded.getWidth(), decoded.getHeight());
            cropped = Bitmap.createBitmap(decoded, c[0], c[1], c[2], c[3]);
            scaled = Bitmap.createScaledBitmap(cropped, OUT_W, OUT_H, true);

            try (OutputStream out = new FileOutputStream(part)) {
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)) return false;
            }
            ok = part.renameTo(target);
            return ok;
        } catch (Exception | OutOfMemoryError e) {
            return false;
        } finally {
            // createBitmap/createScaledBitmap may return their input; recycle each distinct bitmap once.
            if (scaled != null) scaled.recycle();
            if (cropped != null && cropped != scaled) cropped.recycle();
            if (decoded != null && decoded != cropped && decoded != scaled) decoded.recycle();
            if (!ok) part.delete();
        }
    }
}
