package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionSelectionTest {
    @Test fun shortensSelectedBuildsOnly() {
        val dxvk = "dxvk-gplasync-arm64ec-3.1.1-1"
        assertEquals("3.1.1", VersionGroups.selectionTitle(dxvk, "DXVK"))
        assertEquals(dxvk, VersionGroups.title(dxvk, "DXVK"))
        assertEquals("2.14", VersionGroups.selectionTitle("vkd3d-proton-v2.14-x86_64 (v7)", "VKD3D"))
        assertEquals("2610", VersionGroups.selectionTitle("FEXCore-2610-d321f49fb", "FEXCore"))
        assertEquals("241214", VersionGroups.selectionTitle("fexcore_241214", "FEX"))
    }

    @Test fun retainsSpecialValuesAndOtherComponents() {
        assertEquals("None", VersionGroups.selectionTitle("None", "VKD3D"))
        assertEquals("dxvk-custom", VersionGroups.selectionTitle("dxvk-custom", "DXVK"))
        assertEquals("Box64 0.3.8", VersionGroups.selectionTitle("0.3.8", "Box64"))
    }
}
