package com.winlator.cmod.bench;

import org.junit.Test;
import static org.junit.Assert.*;

public class GameIntervalsTest {
    @Test public void countsStrictThresholdsAndSkipsPauses() {
        GameIntervals stats = new GameIntervals();
        long time = 1;
        stats.frame(time);
        for (int i = 0; i < 96; i++) stats.frame(time += 16000000L);
        for (int ms : new int[]{50, 100, 250, 300, 2000}) stats.frame(time += ms * 1000000L);
        assertArrayEquals(new double[]{30, 20, 10, 100, 4, 100, 16, 250, 3, 2, 1, 300},
                stats.snapshot(30, 20, 10, 100, 4), 0);
    }
    @Test public void noFakeSamplesFromAggregateFrames() {
        assertEquals(0, new GameIntervals().snapshot(60, 0, 0, 600, 10)[5], 0);
    }
}
