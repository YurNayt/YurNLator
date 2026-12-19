package com.winlator.cmod.ui.theme;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.winlator.cmod.ui.theme.WallpaperOrientation.*;

public class WallpaperOrientationTest {
    @Test public void lockingAndUnlockingPreserveTheVisibleAngle() {
        for (int display = 0; display < 4; display++) {
            for (int angle = 0; angle < 4; angle++) {
                int stored = storeTurns(angle, true, display);
                assertEquals(angle, visibleTurns(stored, true, display));
                for (int next = 0; next < 4; next++) {
                    int visible = visibleTurns(stored, true, next);
                    assertEquals((angle + display - next + 4) % 4, visible);
                    int unlocked = storeTurns(visible, false, next);
                    assertEquals(visible, visibleTurns(unlocked, false, display));
                    assertEquals((visible + 1) % 4, visibleTurns((stored + 1) % 4, true, next));
                }
            }
        }
    }

    @Test public void oldPortraitLockWorksInBothLandscapeDirections() {
        assertEquals(3, visibleTurns(0, true, 1));
        assertEquals(1, visibleTurns(0, true, 3));
    }

    @Test public void halfTurnKeepsCropDimensions() {
        assertFalse(swapsAxes(0));
        assertTrue(swapsAxes(90));
        assertFalse(swapsAxes(180));
        assertTrue(swapsAxes(270));
    }
}
