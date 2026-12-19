package com.winlator.cmod.ui.theme;

/** Quarter-turns are relative to the screen when unlocked, or to the device when locked. */
final class WallpaperOrientation {
    private WallpaperOrientation() {}

    static int visibleTurns(int stored, boolean locked, int displayRotation) {
        return Math.floorMod(stored - (locked ? displayRotation : 0), 4);
    }

    static int storeTurns(int visible, boolean locked, int displayRotation) {
        return Math.floorMod(visible + (locked ? displayRotation : 0), 4);
    }

    static boolean swapsAxes(int degrees) {
        return degrees % 180 != 0;
    }
}
