package com.winlator.cmod.xserver;

import org.junit.Test;
import static org.junit.Assert.*;

public class OffscreenStatsTest {
    @Test public void capturesSingleAndMixedIntervalsOnce() {
        OffscreenStats.drain();
        OffscreenStats.putImageWindow.incrementAndGet();
        assertTrue(OffscreenStats.drain().contains("putImage to windows 1"));
        assertNull(OffscreenStats.drain());
        OffscreenStats.visibleCpuCopy.incrementAndGet();
        OffscreenStats.presentsCpuCopy.addAndGet(2);
        String line = OffscreenStats.drain();
        assertTrue(line.contains("visible CPU copies 1"));
        assertTrue(line.contains("cpu copy 2"));
        assertNull(OffscreenStats.drain());
    }
}
