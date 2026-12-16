package com.winlator.cmod.xserver;

import com.winlator.cmod.xserver.errors.BadMatch;
import org.junit.Test;

import static org.junit.Assert.*;

public class PixmapManagerTest {
    @Test public void allAdvertisedPixmapDepthsResolveWithoutChangingTheRootVisual() throws BadMatch {
        PixmapManager manager = new PixmapManager();
        for (PixmapFormat format : manager.supportedPixmapFormats) {
            assertEquals(format.depth, manager.getVisualForDepth(format.depth).depth);
        }
        assertSame(manager.visual, manager.getVisualForDepth((byte)32));
        assertNull(manager.getVisual(manager.getVisualForDepth((byte)24).id));
        assertThrows(BadMatch.class, () -> manager.getVisualForDepth((byte)16));
        assertThrows(BadMatch.class, () -> manager.getVisualForDepth((byte)0));
    }

    @Test public void presentAcceptsRgbAndRgbaButRejectsMissingVisualsAndMasks() throws BadMatch {
        PixmapManager manager = new PixmapManager();
        Visual rgb = manager.getVisualForDepth((byte)24);
        Visual rgba = manager.visual;
        assertTrue(PixmapManager.canPresent(rgba, rgb));
        assertTrue(PixmapManager.canPresent(rgb, rgba));
        assertTrue(PixmapManager.canPresent(rgba, rgba));
        assertFalse(PixmapManager.canPresent(rgba, manager.getVisualForDepth((byte)1)));
        assertFalse(PixmapManager.canPresent(null, rgb));
        assertFalse(PixmapManager.canPresent(rgba, null));
    }
}
