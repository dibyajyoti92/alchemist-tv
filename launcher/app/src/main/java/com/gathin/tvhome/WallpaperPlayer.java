package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Displays and rotates a theme's local wallpaper images while Home is visible. */
final class WallpaperPlayer {
    private final FrameLayout root;
    private final ImageView image;
    /** The whole collection, and {@link #files}: the part of it the chosen wallpaper source plays. */
    private List<File> all;
    /**
     * The wallpapers folder when {@link #all} is its whole listing (not an on-TV single-picture choice): re-read
     * on every refresh, source change and due rotation, so pictures a sync adds or removes play without a Home
     * rebuild. Null otherwise.
     */
    private final File folder;
    private final Context context;
    private final boolean captionsOn;
    /** WallpaperMemory: pictures played this round, and when the one on screen appeared (for skips). */
    private final java.util.Set<String> seen;
    private long shownAt = -1;
    /** The last automatic Wallhaven top-up, so fast cycling asks at most once a minute. */
    private static long lastTopUp;
    /** The theme's wallpaper.jpg, a stand-in while the chosen feed has nothing cached. */
    private final File single;
    private final List<File> files;
    private final long interval;
    private final String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    /** config wallpaper_true_color: ARGB_8888 instead of RGB_565. */
    private final Bitmap.Config bitmapConfig;
    private final int height;
    /** wallpaper_dim as an ARGB black, painted into each picture once instead of a full-screen shade view. */
    private final int dimColor;
    /** The picture on screen, released once the next one has been drawn. */
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    /** Spotlight: Home's Watch button has focus, so the picture under it stays put. */
    private boolean held;
    /** Spotlight: told the file name each time a picture appears, so Home can show or hide a card's hero block. */
    private java.util.function.Consumer<String> onShown;
    private String displayed = "";
    /** wallpaper_captions: the shown picture's name from wallpapers/captions.txt; null when off or there are none. */
    private final TextView caption;
    private Map<String, String> names;
    /** wallpaper_moods: the collection's groups by time of day; empty rotates through all of it. */
    private final Map<String, Set<String>> moods;
    /** config.xml latitude and longitude for the sun's times, and today's {sunrise, sunset} once worked out. */
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        this.root = root;
        all = config.wallpapers;
        single = config.wallpaper;
        this.context = context.getApplicationContext();
        File dir = Config.dir(context) == null ? null : new File(Config.dir(context), ThemeFiles.WALLPAPERS);
        folder = dir != null && sameNames(all, WallpaperRotation.images(dir)) ? dir : null;
        captionsOn = config.wallpaperCaptions && config.wallpaperEnabled;
        seen = WallpaperMemory.seen(context);
        files = WallpaperSources.filter(all, single, WallpaperSources.effective(context), WallpaperSources.nsfw(context));
        dropBanned();
        interval = config.wallpaperRotationMinutes * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        // The dim is painted into the picture (decode), so no full-screen shade layer is drawn on every frame.
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        preferences = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : context.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : context.getString(R.string.longitude);
        // Playback state belongs to one collection. Changing the collection starts from its first
        // picture instead of resuming a filename that belonged to the previous one.
        String collection = collectionKey(files);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty()
                ? WallpaperCaptions.read(all.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(context, root, config.switchRow);
        if (config.wallpaperEnabled && !files.isEmpty()) {
            root.addView(image, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            showFirst();
        }
    }

    /**
     * The picture Home opens with is decoded right here, on the main thread, as the single wallpaper always was:
     * Home's first frame already has it instead of drawing the plain colour and the picture popping in later.
     * Only the later changes of a rotation decode in the background.
     */
    private void showFirst() {
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = shownCard(previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        while (first != null) {
            Bitmap bitmap = decode(first);
            if (bitmap != null) {
                show(bitmap);
                // The picture covers the whole screen: the root's plain colour under it is overdraw.
                root.setBackground(null);
                displayed = first.getName();
                showCaption(false);
                if (!displayed.equals(previous)) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
                return;
            }
            files.remove(first);   // unreadable or over 4K: try another, or keep the plain colour
            playable = playable();
            first = WallpaperRotation.pick(playable, previous, order, random);
        }
    }

    void start() {
        active = true;
        update();
    }

    void stop() {
        active = false;
    }

    /** The pictures the rotation picks from now: wallpaper_moods' group for the time of day, or the whole collection. */
    private List<File> playable() {
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods, WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    void close() {
        active = false;
        closed = true;
        decoder.shutdownNow();
    }

    void update() {
        if (!active || closed || loading || held) return;
        if (WallpaperRotation.due(preferences.getLong("changed", 0), System.currentTimeMillis(), interval)) rescan();
        if (files.isEmpty()) return;
        String previous = preferences.getString("image", "");
        // A picture outside the time of day's group (the group changed) is replaced at once, not after the interval.
        List<File> playable = playable();
        File selected = WallpaperRotation.find(playable, previous);
        if (selected == null) selected = shownCard(previous);   // a mixed-in card plays out its turn
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = pickFresh(playable, previous);
        }
        if (selected == null || selected.getName().equals(displayed)) return;
        load(selected, !selected.getName().equals(previous) || changed == 0);
    }

    /**
     * alchemist_header's refresh button: another picture now, chosen as a timed change would be, and the rotation
     * timer restarted from it. Nothing happens when the only picture to choose from is the one on screen.
     */
    void next() {
        if (!active || closed || loading) return;
        // Pressed within a minute of the picture appearing: a skip; the second skip of a picture bans it.
        if (!displayed.isEmpty() && shownAt >= 0
                && WallpaperMemory.isSkip(android.os.SystemClock.elapsedRealtime() - shownAt)
                && WallpaperMemory.recordSkip(context, displayed)) {
            ban(displayed);
        }
        rescan();
        File selected = pickFresh(playable(), displayed);
        if (selected != null && !selected.getName().equals(displayed)) load(selected, true);
        topUp();
    }

    /** Spotlight's mixed mode: cards slip into another source's rotation (Content only plays them as its feed). */
    private boolean mixing() {
        return WallpaperSources.mix(context) && !WallpaperSources.CONTENT.equals(WallpaperSources.effective(context));
    }

    /** The mixed-in card named {@code name}, while mixing is on and it is still on disk; else null. */
    private File shownCard(String name) {
        return mixing() ? WallpaperRotation.find(WallpaperSources.cards(all), name) : null;
    }

    /** Home's hook for Spotlight; called at once for the picture already on screen. */
    void setOnShown(java.util.function.Consumer<String> listener) {
        onShown = listener;
        if (listener != null && !displayed.isEmpty()) listener.accept(displayed);
    }

    /** While held (Watch focused) the rotation waits; a refresh press still changes the picture. */
    void setHeld(boolean held) {
        this.held = held;
    }

    /** Shuffle plays every picture once before any repeats (WallpaperMemory); sequential order is unchanged. */
    private File pickFresh(List<File> playable, String current) {
        if (mixing()) {
            List<File> cards = WallpaperSources.cards(all);
            if (!cards.isEmpty()) {
                int since = preferences.getInt("mix_count", 0);
                if (Spotlight.cardTurn(since)) {
                    preferences.edit().putInt("mix_count", 0).apply();
                    return WallpaperRotation.pick(cards, current, WallpaperRotation.ORDER_SHUFFLE, random);
                }
                preferences.edit().putInt("mix_count", since + 1).apply();
            }
        }
        if (!WallpaperRotation.ORDER_SHUFFLE.equals(order)) return WallpaperRotation.pick(playable, current, order, random);
        List<String> names = new ArrayList<>();
        for (File file : playable) names.add(file.getName());
        String name = WallpaperMemory.next(names, seen, current, random);
        WallpaperMemory.saveSeen(context, seen);   // next() may have started a new round
        return name == null ? null : WallpaperRotation.find(playable, name);
    }

    /** A banned picture leaves the rotation now; a Wallhaven one is deleted too (the sync drops Tastemaker ones). */
    private void ban(String name) {
        files.removeIf(file -> file.getName().equals(name));
        if (WallpaperMemory.wallhavenId(name) != null) {
            for (File file : all) if (file.getName().equals(name)) file.delete();
        }
    }

    private void dropBanned() {
        java.util.Set<String> banned = WallpaperMemory.banned(context);
        if (!banned.isEmpty()) files.removeIf(file -> banned.contains(file.getName()));
    }

    /** Fewer than 5 unseen Wallhaven pictures left: fetch a fresh batch in the background, at most once a minute. */
    private void topUp() {
        if (folder == null || context.getString(R.string.wallhaven_key).isEmpty()
                || !WallpaperSources.wantsWallhaven(WallpaperSources.effective(context))) return;
        int unseen = 0;
        for (File file : files) {
            String name = file.getName();
            if (WallpaperMemory.wallhavenId(name) != null && !seen.contains(name)) unseen++;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (unseen >= 5 || (lastTopUp != 0 && now - lastTopUp < 60_000)) return;
        lastTopUp = now;
        TastemakerSync.fetchWallhavenNow(context, added -> { });
    }

    /** The refresh button's source chooser: rotate through {@code source}'s pictures from now, starting at once. */
    void useSource(String source, boolean nsfw) {
        rescan();
        List<File> chosen = WallpaperSources.filter(all, single, source, nsfw);
        files.clear();
        files.addAll(chosen);
        dropBanned();
        next();
    }

    /** Re-reads the folder (a cheap listing of at most 100 files) and the captions when they changed. */
    private void rescan() {
        if (folder == null) return;
        List<File> fresh = WallpaperRotation.images(folder);
        if (sameNames(fresh, all)) return;
        all = fresh;
        files.clear();
        files.addAll(WallpaperSources.filter(all, single, WallpaperSources.effective(context),
                WallpaperSources.nsfw(context)));
        dropBanned();
        java.util.Set<String> present = new java.util.HashSet<>();
        for (File file : all) present.add(file.getName());
        if (seen.retainAll(present)) WallpaperMemory.saveSeen(context, seen);   // forget files that are gone
        if (captionsOn) names = WallpaperCaptions.read(folder);
    }

    private static boolean sameNames(List<File> a, List<File> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).getName().equals(b.get(i).getName())) return false;
        return true;
    }

    /** Decodes a picture in the background and puts it on screen; save records it with the time of the change. */
    private void load(File next, boolean save) {
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decode(next);
            root.post(() -> {
                loading = false;
                if (closed || !active) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(next);
                    Log.w("TvHome.Wallpaper", "Skipping unreadable image: " + next.getName());
                    update();
                    return;
                }
                show(bitmap);
                displayed = next.getName();
                shownAt = android.os.SystemClock.elapsedRealtime();
                if (seen.add(displayed)) WallpaperMemory.saveSeen(context, seen);
                showCaption(true);
                if (onShown != null) onShown.accept(displayed);
                if (save) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
            });
        });
    }

    /**
     * Small light text under the top-right buttons, above everything else and never focusable. It sits where the
     * top bar ends in every layout, so it does not cover the clock, the stats line or the tiles.
     */
    private static TextView makeCaption(Context context, FrameLayout root, boolean switchRow) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp));
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
            // the system font is fine
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(110 * dp);
        params.setMarginEnd(Math.round(62 * dp));
        if (switchRow) {
            // Alchemist fork: small and dim at the right end of the "Switch to" row, as in the mockup.
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
            text.setTextColor(0x8CFFFFFF);
            text.setLetterSpacing(0.08f);
            text.setMaxWidth(Math.round(300 * dp));
            try {
                text.setTypeface(UiFont.get(context, R.string.font_light));
            } catch (Exception ignored) {
                // the regular font is fine
            }
            params.gravity = Gravity.BOTTOM | Gravity.END;
            params.topMargin = 0;
            params.bottomMargin = Math.round(33 * dp);
            params.setMarginEnd(Math.round(48 * dp));
        }
        root.addView(text, params);
        return text;
    }

    /** The displayed picture's name, faded across a change; a picture without a name hides the caption. */
    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            caption.setText(name);
            caption.animate().alpha(1f).setDuration(350).start();
        }).start();
    }

    /** Names plus sizes: enough to notice a different collection without hashing every image. */
    private static String collectionKey(List<File> images) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length()).append(';');
        return key.toString();
    }

    /** Puts a picture on screen and releases the previous one after a frame has drawn the new one. */
    private void show(Bitmap bitmap) {
        Bitmap old = current;
        current = bitmap;
        image.setImageBitmap(bitmap);
        if (old != null && old != bitmap) image.postDelayed(old::recycle, 500);
    }

    private Bitmap decode(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int width = options.outWidth, height = options.outHeight;
            if (width <= 0 || height <= 0) return null;
            int sample = WallpaperSize.sampleSize(width, height, this.width, this.height);
            if (!WallpaperSize.accepted(width / sample, height / sample)) return null;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            int[] scale = WallpaperSize.coverScale(width / sample, height / sample, this.width, this.height);
            if (scale != null) {
                options.inScaled = true;
                options.inDensity = scale[0];
                options.inTargetDensity = scale[1];
            }
            options.inPreferredConfig = bitmapConfig;
            options.inMutable = dimColor != 0;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            if (decoded == null) return null;
            if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
            // One copy in GPU memory instead of a software bitmap plus its texture; the decode stays off the UI
            // thread for rotations, and Home's return no longer uploads 4-8 MB to the GPU.
            Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
            if (gpu == null) return decoded;
            decoded.recycle();
            return gpu;
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }
}
