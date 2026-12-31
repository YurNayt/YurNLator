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

    @Test fun runtimeLabelHidesArmArchitectureButKeepsBuildAndLayer() {
        assertEquals("Proton-DroidDeck-Proton-11.0-19.1-v21-21",
            wineDisplayName("Proton-DroidDeck-Proton-11.0-19.1-arm64ec-v21-21"))
        assertEquals("Wine-10.0", wineDisplayName("Wine-10.0-ARM64"))
        assertEquals("Wine-10.0-x86_64", wineDisplayName("Wine-10.0-x86_64"))
    }

    @Test fun fullscreenDependsOnPhysicalDisplayProportions() {
        assertEquals("fullscreen", resolutionAspect("1560x720", 2340, 1080))
        assertEquals("fullscreen", resolutionAspect("1280x720", 1920, 1080))
        assertEquals("fullscreen", resolutionAspect("1551x720", 2326, 1080))
        assertEquals("19.5:9", resolutionAspect("1560x720", 2560, 1600))
        assertEquals("16:9", resolutionAspect("1280x720", 2340, 1080))
        assertEquals("4:3", resolutionAspect("1024x768", 2340, 1080))
        assertEquals("16:10", resolutionAspect("1440x900", 2340, 1080))
        assertEquals("5:4", resolutionAspect("1280x1024", 2340, 1080))
        assertEquals("", resolutionAspect("0x0", 2340, 1080))
        assertEquals("", resolutionAspect("custom", 2340, 1080))
    }
}
