package com.winlator.cmod.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkSampleSizeTest {
    @Test fun boundsLargeImagesWithoutUpsamplingSmallOnes() {
        assertEquals(1, artworkSampleSize(256, 384))
        assertEquals(1, artworkSampleSize(1024, 1024))
        assertEquals(2, artworkSampleSize(1025, 1024))
        assertEquals(4, artworkSampleSize(3840, 1024))
        assertEquals(2, artworkSampleSize(3840, 2048))
    }
}
