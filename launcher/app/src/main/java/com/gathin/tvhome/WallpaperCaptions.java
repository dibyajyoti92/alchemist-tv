package com.gathin.tvhome;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Names for a wallpaper collection (wallpaper_captions): {@code wallpapers/captions.txt}, one
 * "filename<TAB>name" per line. Blank lines, lines starting with # and lines without a tab are skipped; a name
 * is cut to {@link #MAX_LENGTH} characters. No Android types, so it is tested on the JVM.
 */
final class WallpaperCaptions {
    static final String FILE_NAME = "captions.txt";
    static final int MAX_LENGTH = 80;

    private WallpaperCaptions() { }

    static Map<String, String> parse(List<String> lines) {
        Map<String, String> names = new HashMap<>();
        for (String line : lines) {
            if (line == null || line.trim().isEmpty() || line.trim().startsWith("#")) continue;
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            String file = line.substring(0, tab).trim();
            String name = line.substring(tab + 1).trim();
            if (file.isEmpty() || name.isEmpty()) continue;
            if (name.length() > MAX_LENGTH) name = name.substring(0, MAX_LENGTH).trim();
            names.put(file, name);
        }
        return names;
    }

    /** The names in {@code folder}/captions.txt, or none when the file is missing or unreadable. */
    static Map<String, String> read(File folder) {
        File file = folder == null ? null : new File(folder, FILE_NAME);
        if (file == null || !file.isFile() || file.length() > 256 * 1024) return Collections.emptyMap();
        try {
            return parse(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    /**
     * captions.txt after a sync: a theme's own lines stay; a synced feed's line ({@code tm-}/{@code wh-}) stays
     * while its picture is in {@code present} and no {@code fresh} line replaces it; then the fresh lines.
     */
    static List<String> merge(List<String> existing, List<String> fresh, Set<String> present) {
        Set<String> replaced = new HashSet<>();
        for (String line : fresh) replaced.add(line.substring(0, Math.max(0, line.indexOf('\t'))));
        List<String> all = new ArrayList<>();
        for (String line : existing) {
            int tab = line.indexOf('\t');
            String file = tab < 0 ? "" : line.substring(0, tab);
            boolean synced = line.startsWith("tm-") || line.startsWith(Wallhaven.PREFIX)
                    || line.startsWith(Wallhaven.Kind.NSFW.prefix);
            if (!synced || (present.contains(file) && !replaced.contains(file))) all.add(line);
        }
        all.addAll(fresh);
        return all;
    }
}
