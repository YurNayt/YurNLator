package com.winlator.cmod.ui.container

import org.junit.Assert.assertEquals
import org.junit.Test

class ContainerVersionLabelsTest {
    @Test fun bothWrapperVersionsAreVisible() {
        assertEquals("DXVK 2.7\nVKD3D 3.0", wrapperVersions("dxvk+vkd3d", "2.7", "3.0", "None"))
        assertEquals("DXVK-async-2.0\nVKD3D · Нет", wrapperVersions("DXVK+VKD3D", "DXVK-async-2.0", "None", "Нет"))
    }

    @Test fun inactiveWrappersAreNotShown() {
        assertEquals("WineD3D", wrapperVersions("WineD3D", "2.7", "3.0", "None"))
        assertEquals("DXVK 2.7", wrapperVersions("dxvk", "2.7", "3.0", "None"))
    }

    @Test fun translatorMatchesWineArchitectureAndSelection() {
        assertEquals("Box64 0.4.5", translatorVersions(false, "FEXCore", null, "2611", "0.4.5"))
        assertEquals("FEXCore 2611", translatorVersions(true, "fexcore", null, "2611", "0.4.2"))
        assertEquals("FEXCore 2611\nWOWBox64 0.4.2", translatorVersions(true, "WOWBox64", null, "2611", "0.4.2"))
        assertEquals("Cross86 r8", translatorVersions(true, "Cross86:r8", "r8", "2611", "0.4.2"))
    }
}
