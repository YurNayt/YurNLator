package com.winlator.cmod.core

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
        val full = "Rutabaga Mesa v27.0.0 Test"
        assertEquals(full, DriverNames.selection(full))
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
