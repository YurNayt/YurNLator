package com.winlator.cmod.ui.container

import org.junit.Assert.*
import org.junit.Test

class ContainerDialogSizeTest {
    @Test fun rotationMovesActionsToTheFooterAndBack() {
        for ((wide, short) in listOf(840f to 390f, 1280f to 800f, 960f to 900f)) {
            val landscape = containerDialogSize(wide, short)
            assertTrue(landscape.landscape)
            assertEquals(short * .8f, landscape.height, .01f)
            assertTrue(landscape.width < minOf(940f, wide * .92f))
            assertTrue(landscape.railWidth in 168f..206f)

            val portrait = containerDialogSize(short, wide)
            assertFalse(portrait.landscape)
            assertFalse(portrait.largeRail)
            assertEquals(0f, portrait.railWidth, 0f)
            assertEquals(wide * .8f, portrait.height, .01f)
            assertEquals(landscape, containerDialogSize(wide, short))
        }
    }

    @Test fun compactWindowsKeepQuickActionsInTheBody() {
        assertFalse(containerDialogSize(450f, 360f).largeRail)
        assertFalse(containerDialogSize(720f, 320f).largeRail)
        assertFalse(containerDialogSize(600f, 600f).landscape)
        assertTrue(containerDialogSize(780f, 360f).largeRail)
    }

    @Test fun tabletRailIsCappedWithoutShrinkingTheBodyToPhoneWidth() {
        val size = containerDialogSize(1280f, 800f)
        assertEquals(840f, size.width, 0f)
        assertEquals(206f, size.railWidth, 0f)
        assertTrue(size.width - size.railWidth >= 600f)
    }
}
