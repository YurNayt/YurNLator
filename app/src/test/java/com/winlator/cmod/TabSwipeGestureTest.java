package com.winlator.cmod;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class TabSwipeGestureTest {
    private final TabSwipeGesture gesture = new TabSwipeGesture(8, 1f);

    @Test public void dragSwitchesOnceBeforeRelease() {
        gesture.begin(200, 200, 0, 400);
        assertEquals(0, gesture.direction(186, 206, 70, false));
        assertEquals(1, gesture.direction(151, 224, 240, false));
        assertEquals(0, gesture.direction(102, 230, 300, true));
        gesture.begin(100, 100, 400, 400);
        assertEquals(-1, gesture.direction(154, 90, 600, false));
    }

    @Test public void shortFlickNeedsSpeedAndDistance() {
        gesture.begin(200, 200, 0, 400);
        assertEquals(1, gesture.direction(176, 202, 50, true));
        gesture.begin(200, 200, 0, 400);
        assertEquals(0, gesture.direction(176, 202, 350, true));
        gesture.begin(200, 200, 0, 400);
        assertEquals(0, gesture.direction(191, 200, 12, true));
    }

    @Test public void verticalScrollAndChildGesturesStayWithChild() {
        gesture.begin(200, 200, 0, 400);
        assertEquals(0, gesture.direction(204, 217, 20, false));
        assertEquals(0, gesture.direction(340, 224, 210, true));
        gesture.begin(200, 200, 0, 400);
        gesture.cancel();
        assertEquals(0, gesture.direction(300, 203, 70, true));
    }

    @Test public void ignoresEdgesAndDiagonalDrags() {
        gesture.begin(4, 200, 0, 400);
        assertEquals(0, gesture.direction(140, 200, 50, true));
        gesture.begin(395, 200, 0, 400);
        assertEquals(0, gesture.direction(250, 200, 50, true));
        gesture.begin(200, 200, 0, 400);
        assertEquals(0, gesture.direction(260, 250, 120, true));
    }

    @Test public void distancesScaleWithScreenDensity() {
        TabSwipeGesture dense = new TabSwipeGesture(24, 3f);
        dense.begin(500, 300, 0, 1200);
        assertEquals(0, dense.direction(450, 300, 30, false));
        assertEquals(1, dense.direction(365, 300, 180, false));
    }
}
