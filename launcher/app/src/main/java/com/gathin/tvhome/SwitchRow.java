package com.gathin.tvhome;

import java.util.List;
import java.util.Locale;

/** switch_row (Alchemist fork): the pills under the dock for named inputs, then Live TV. Pure, so it is JVM-tested. */
final class SwitchRow {
    enum Icon { CONTROLLER, STICK, HDMI, TV }

    private static final String[] CONSOLES = {"playstation", "ps5", "ps4", "xbox", "switch"};
    private static final String[] STREAMERS = {"fire", "stick", "chromecast", "roku"};
    private static final int MAX_TEXT = 22;

    private SwitchRow() {
    }

    /** The pill's icon from the name given to the input in Settings > Inputs. */
    /** A pill's live dot: only while the TV reports the device on (not standby, unplugged, or unknown as -1). */
    static boolean live(int state) {
        return state == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED;
    }

    static Icon iconFor(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        for (String k : CONSOLES) if (l.contains(k)) return Icon.CONTROLLER;
        for (String k : STREAMERS) if (l.contains(k)) return Icon.STICK;
        return Icon.HDMI;
    }

    /** The name, trimmed, cut to 22 characters with an ellipsis so four pills still fit the row. */
    static String pillText(String label) {
        String t = label.trim();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT - 1) + "…" : t;
    }

    /** The first max named inputs; Live TV then makes the last pill. */
    static <T> List<T> firstNamed(List<T> inputs, int max) {
        return inputs.subList(0, Math.min(max, inputs.size()));
    }
}
