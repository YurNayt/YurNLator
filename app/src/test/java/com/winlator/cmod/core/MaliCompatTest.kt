package com.winlator.cmod.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaliCompatTest {
    @Test fun vkd3dCatalogHasNoVersionCeiling() {
        for (version in listOf("2.8", "2.14.1", "3.0.1", "3.1", "3.2")) {
            assertTrue(MaliCompat.fits("VKD3D", "vkd3d-proton-$version"))
            assertTrue(MaliCompat.fits("VKD3D", "vkd3d-proton-arm64ec-$version"))
        }
        assertFalse(MaliCompat.fits("VKD3D", "vkd3d-proton-3.2-Adreno"))
        assertFalse(MaliCompat.fits("VKD3D", "3.1-Turnip"))
    }
}
