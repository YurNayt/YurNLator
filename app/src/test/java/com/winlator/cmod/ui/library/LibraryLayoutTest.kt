package com.winlator.cmod.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLayoutTest {
    @Test fun fitsWholeCoversOnPhonesAndTablets() {
        for ((width, height) in listOf(560f to 170f, 740f to 220f, 920f to 420f, 1280f to 540f)) {
            val cover = carouselCoverWidth(width, height)
            val columns = (width + COVER_GAP_DP) / (cover + COVER_GAP_DP)
            assertEquals(kotlin.math.round(columns), columns, .001f)
            assertTrue(columns >= 4f)
            assertTrue(cover * 1.5f <= height + .001f)
        }
    }

    @Test fun tabletShowsMoreGamesAsWidthIncreases() {
        assertEquals(5, ((920f + COVER_GAP_DP) / (carouselCoverWidth(920f, 420f) + COVER_GAP_DP)).toInt())
        assertEquals(7, ((1280f + COVER_GAP_DP) / (carouselCoverWidth(1280f, 540f) + COVER_GAP_DP)).toInt())
    }

    @Test fun collapsedViewportKeepsPositivePageSize() {
        assertTrue(carouselCoverWidth(0f, 0f) > 0f)
    }
}
