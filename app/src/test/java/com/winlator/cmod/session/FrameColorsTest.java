package com.winlator.cmod.session;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class FrameColorsTest {
    @Test public void distinguishesRedBlackAndBlueIgnoringAlpha() {
        FrameColors stats = new FrameColors();
        assertEquals("empty", stats.toString());
        stats.add(0xffff0000);
        stats.add(0x00ff0000);
        stats.add(0xff000000);
        stats.add(0xff0000ff);
        assertEquals("meanRGB=127,0,63 red=50% black=25%", stats.toString());
    }
}
