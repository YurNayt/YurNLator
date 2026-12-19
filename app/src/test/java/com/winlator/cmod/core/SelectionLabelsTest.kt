package com.winlator.cmod.core

import com.winlator.cmod.contents.PanVkTargets
import com.winlator.cmod.ui.settings.choiceLabel
import com.winlator.cmod.ui.settings.presetLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionLabelsTest {
    @Test fun gpuVersions() {
        assertEquals("v27.0.0 R3", DriverNames.selection("Mesa Turnip-v27.0.0-20261030-r3-710-720"))
        assertEquals("DD v27.0.0 R3", DriverNames.selection("DD_Turnip_v27.0.0_R3"))
        assertEquals("v891.11", DriverNames.selection("Qualcomm v891.11 A8xx"))
        assertEquals("v39", DriverNames.selection("Turnip v27.0.0 A8xx V39", "builtin:stevenmxz"))
        assertEquals("v32", DriverNames.selection("tu_v32 — mainline-turnip-sync-V32.zip"))
        val other = "Turnip_MTR_v1.9.1-p_Axxx"
        assertEquals(DriverNames.parse(other).title, DriverNames.selection(other))
        assertEquals("Rutabaga 26.10.30", DriverNames.selection("Rutabaga-26.10.30 Mesa 26.3.0-devel"))
    }

    @Test fun maliReleaseLabels() {
        assertEquals("Mesa 26.3.1-devel", DriverNames.selection("Mesa-PanVK-26.3.1 (git-795ca7ff)"))
        assertEquals("Mesa 26.3.1-devel", DriverNames.selection("panvk-kbase-v26.3.1"))
        assertEquals("FristOneRR 3.0", DriverNames.selection("FristOneRR 3.0 (Mesa 26.3.0-devel)"))
        assertEquals("FristOneRR 4.0.1", DriverNames.selection("PanVK-FristOneRR-v4.0.1.zip"))
        assertEquals("Faux123 2.0.0", DriverNames.selection(PanVkTargets.FAUX_ASSET))
        assertEquals("Faux123 2.0.0", DriverNames.selection(PanVkTargets.FAUX_ID))
        assertEquals("Faux123 1.1.9", DriverNames.selection("panvk_faux123_v1.1.9.adpkg.zip"))
        assertEquals("July 13", choiceLabel("BCn layer (Winlator Mali)", "july13", "July 13 (пара Wrapper-Default)"))
    }

    @Test fun bundledFauxTargets() {
        for (gpu in listOf("G57", "G77", "G610", "G615", "G710")) {
            assertEquals(true, PanVkTargets.model("Mali-$gpu MC2") in PanVkTargets.fauxModels)
            assertEquals(null, PanVkTargets.warningTarget("Mali-$gpu", PanVkTargets.FAUX_ID))
        }
        assertEquals(false, PanVkTargets.model("Mali-G720") in PanVkTargets.fauxModels)
        assertEquals(false, PanVkTargets.model("Adreno 740") in PanVkTargets.fauxModels)
    }

    @Test fun maliModelsAndArchitecturesAreNotVersions() {
        assertEquals("v26.2.0 R2", DriverNames.selection("panvk-G610-v26.2.0-r2"))
        assertEquals("v1.4", DriverNames.selection("PanVK v1.4 G615"))
        assertEquals("r54p0", DriverNames.selection("Mali-G715 r54p0"))
        assertEquals("Авто · PanVK v10", DriverNames.selection("Авто · PanVK v10"))
        assertEquals("PanVK G610", DriverNames.selection("PanVK G610"))
    }

    @Test fun collapsedChoices() {
        assertEquals("Wayland", choiceLabel("Display backend", "Wayland (experimental)", "Wayland (эксп.)"))
        assertEquals("Основной", choiceLabel("Startup Selection", "Essential", "Основной (только нужные службы)"))
        assertEquals("XInput+DInput", choiceLabel("Gamepad API", "XInput + DirectInput", ""))
        assertEquals("PC", choiceLabel("Gamepad API", "PC (keyboard + mouse)", ""))
        assertEquals("Авто", choiceLabel("Gamepad API", "Auto", "Авто"))
        assertEquals("Родная (Windows)", choiceLabel("d3d", "Native (Windows)", "Родная (Windows)"))
        assertEquals("Performance(x87)", presetLabel("PERFORMANCE_X87_OFF", ""))
        assertEquals("Extreme(TSO) wn", presetLabel("EXTREME_TSO", ""))
        assertEquals("GH Performance", presetLabel("gamehub", ""))
        assertEquals("My preset", presetLabel("CUSTOM1", "My preset"))
    }
}
