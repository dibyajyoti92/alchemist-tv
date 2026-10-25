package com.gathin.tvhome;

import java.util.Random;

/**
 * The ambient idle screen's rules (Alchemist fork, home_idle_ambient): where its overlay drifts, which keys it eats
 * and when it may start. No Android types beyond KeyEvent's int constants, so it is tested on the JVM.
 */
final class Ambient {
    /** The overlay's margin from the screen's edges, how far it may drift, and its widest line (all dp). */
    static final int MARGIN_DP = 64, ROOM_X_DP = 240, ROOM_Y_DP = 120, LINE_MAX_DP = 560;

    private Ambient() { }

    /** A spot inside {@code [0, roomX] × [0, roomY]}; no room means the corner. Moved every minute against burn-in. */
    static int[] offset(Random random, int roomX, int roomY) {
        return new int[]{roomX <= 0 ? 0 : random.nextInt(roomX + 1), roomY <= 0 ? 0 : random.nextInt(roomY + 1)};
    }

    /** While ambient, every key action is Home's: the wake key's press and its release never reach a tile. */
    static boolean consumes(boolean ambient, int action) {
        return ambient;
    }

    /** Only from Home itself in front with nothing over it: no popup, menu, dialog or library. */
    static boolean mayStart(boolean resumed, boolean windowFocus, boolean popupOpen) {
        return resumed && windowFocus && !popupOpen;
    }
}
