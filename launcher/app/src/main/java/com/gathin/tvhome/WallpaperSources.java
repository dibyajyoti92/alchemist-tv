package com.gathin.tvhome;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Which synced feed the wallpaper rotation plays (Alchemist fork): Tastemaker ({@code tm-} files), Wallhaven
 * ({@code wh-} files) or both. config.xml wallpaper_source is the default; holding OK on the header's refresh
 * button saves an on-TV choice that wins over it. The file rules are pure and tested on the JVM.
 */
final class WallpaperSources {
    static final String TASTEMAKER = "tastemaker", WALLHAVEN = "wallhaven", BOTH = "both";
    /** Spotlight: only content cards ({@code sp-} files). */
    static final String CONTENT = "content";
    private static final String PREFS = "wallpaper_rotation", KEY = "source", NSFW_KEY = "nsfw", MIX_KEY = "mix";
    private static final String NSFW_PREFIX = Wallhaven.Kind.NSFW.prefix;

    private WallpaperSources() { }

    static boolean valid(String source) {
        return TASTEMAKER.equals(source) || WALLHAVEN.equals(source) || BOTH.equals(source) || CONTENT.equals(source);
    }

    static boolean wantsTastemaker(String source) {
        return !WALLHAVEN.equals(source);
    }

    static boolean wantsWallhaven(String source) {
        return !TASTEMAKER.equals(source);
    }

    /** True when {@code fileName} belongs to {@code source}'s feed; an unknown source counts as both. */
    static boolean accepts(String fileName, String source) {
        return accepts(fileName, source, false);
    }

    /** As above; NSFW Wallhaven pictures (wn-) play only with {@code nsfw} on and a source that plays Wallhaven. */
    static boolean accepts(String fileName, String source, boolean nsfw) {
        if (CONTENT.equals(source)) return fileName.startsWith(Spotlight.PREFIX);
        if (fileName.startsWith(Spotlight.PREFIX)) return false;   // cards play under Content only or mixed in
        if (fileName.startsWith(NSFW_PREFIX)) return nsfw && wantsWallhaven(source);
        boolean tm = fileName.startsWith("tm-"), wh = fileName.startsWith(Wallhaven.PREFIX);
        if (TASTEMAKER.equals(source)) return tm;
        if (WALLHAVEN.equals(source)) return wh;
        return tm || wh;
    }

    private static boolean synced(String name) {
        return name.startsWith("tm-") || name.startsWith(Wallhaven.PREFIX) || name.startsWith(NSFW_PREFIX)
                || name.startsWith(Spotlight.PREFIX);
    }

    /**
     * The pictures of {@code source}'s feed. While that feed has none cached, the theme's own pictures stand in:
     * those in the collection without a {@code tm-}/{@code wh-} prefix, else its {@code single} wallpaper.jpg,
     * else the whole collection, so Home never goes blank. A collection with no synced files plays as before.
     */
    static List<File> filter(List<File> all, File single, String source) {
        return filter(all, single, source, false);
    }

    static List<File> filter(List<File> all, File single, String source, boolean nsfw) {
        // Content only with no card cached yet plays the Tastemaker/Wallhaven pictures, never NSFW ones.
        if (CONTENT.equals(source) && cards(all).isEmpty()) return filter(all, single, BOTH, false);
        List<File> feed = new ArrayList<>(), theme = new ArrayList<>();
        for (File file : all) {
            String name = file.getName();
            if (accepts(name, source, nsfw)) feed.add(file);
            else if (!synced(name)) theme.add(file);
        }
        if (!feed.isEmpty()) return feed;
        if (!theme.isEmpty()) return theme;
        if (single != null) theme.add(single);
        if (!theme.isEmpty()) return theme;
        // Never fall back to NSFW pictures while the mode is off.
        List<File> rest = new ArrayList<>();
        for (File file : all) if (nsfw || !file.getName().startsWith(NSFW_PREFIX)) rest.add(file);
        return rest;
    }

    /** The on-TV choice, else config.xml wallpaper_source, else both. */
    static String chosen(Context ctx) {
        String saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        if (valid(saved)) return saved;
        String fallback = ctx.getString(R.string.wallpaper_source).trim();
        return valid(fallback) ? fallback : BOTH;
    }

    /**
     * What the rotation and the sync use. Without a Wallhaven key (launcher/local.properties wallhaven.key, empty
     * in a build without one) the Wallhaven feed is off, so Wallhaven and Both play Tastemaker until a key exists.
     */
    static String effective(Context ctx) {
        return ctx.getString(R.string.wallhaven_key).isEmpty() ? TASTEMAKER : chosen(ctx);
    }

    /** The PIN-unlocked NSFW mode; a build without nsfw.pin in local.properties never turns it on. */
    static boolean nsfw(Context ctx) {
        return !ctx.getString(R.string.nsfw_pin).isEmpty()
                && ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(NSFW_KEY, false);
    }

    static void saveNsfw(Context ctx, boolean on) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(NSFW_KEY, on).apply();
    }

    /** The {@code sp-} files: the cards the mixed mode slips into the rotation. */
    static List<File> cards(List<File> all) {
        List<File> cards = new ArrayList<>();
        for (File file : all) if (file.getName().startsWith(Spotlight.PREFIX)) cards.add(file);
        return cards;
    }

    /** "Content cards: on": with any source but Content only, every third picture is a card. */
    static boolean mix(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(MIX_KEY, false);
    }

    static void saveMix(Context ctx, boolean on) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(MIX_KEY, on).apply();
    }

    /** Spotlight plays at all: Content only chosen, or cards mixed in. */
    static boolean spotlightOn(Context ctx) {
        return CONTENT.equals(chosen(ctx)) || mix(ctx);
    }

    static void save(Context ctx, String source) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, source).apply();
    }
}
