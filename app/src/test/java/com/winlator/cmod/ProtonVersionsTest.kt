package com.winlator.cmod

import com.winlator.cmod.core.ProtonVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtonVersionsTest {
    @Test fun layerLabelUsesOnlyExplicitLayerTags() {
        assertEquals("v21", ProtonVersions.layerLabel("Proton-11.0-3-arm64ec (v21)"))
        assertEquals("v7", ProtonVersions.layerLabel("Wine-10.0-x86_64 (V7)"))
        assertEquals("v19", ProtonVersions.layerLabel("Proton-11.0-3-arm64ec-v19-19"))
        assertNull(ProtonVersions.layerLabel("Proton-11.0-3-arm64ec"))
        assertNull(ProtonVersions.layerLabel("Wine-10.0-x86_64"))
    }

    @Test fun updatesOnlyMatchSameArchitectureFlavorAndMajorVersion() {
        assertNull(ProtonVersions.newerThan("Proton 11.0-1 arm64ec", listOf("Proton 11.0-2 x86_64")))
        assertNull(ProtonVersions.newerThan("Proton 9.0-1 arm64ec", listOf("Proton 10.0-5 arm64ec")))
        assertNull(ProtonVersions.newerThan("Wine 9.0 arm64ec", listOf("Proton 10.0-5 arm64ec")))
        assertNull(ProtonVersions.newerThan("Proton 11.0-1 arm64ec", listOf("DD Proton 11.0-2 arm64ec")))
        assertEquals("Proton 11.0-2 arm64ec", ProtonVersions.newerThan(
            "Proton 11.0-1 arm64ec", listOf("Proton 11.0-2 arm64ec", "Proton 11.0-1 x86_64")
        ))
    }
}
