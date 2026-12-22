package com.winlator.cmod.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentVariablesEditorTest {
    @Test fun customTextSurvivesClearingAndBooleanPrefixes() {
        for (value in listOf("10", "1", "", "0", "true", "false", "", "HEAP_ISOLATE")) {
            val raw = "FIRST=a YDC_MODE=$value LAST=z"
            val rows = parseEnvironmentVariables(raw)
            assertEquals(3, rows.size)
            assertEquals(value, rows[1].value)
            assertEquals(EnvValueKind.TEXT, environmentVariableSpec(rows[1]).kind)
            assertEquals(raw, serializeEnvironmentVariables(rows))
        }
        assertTrue(environmentVariableSpec(EditableEnvVariable("YDC_VK_DEEP", "1")).hasToggle)
    }

    @Test fun knownControlsAndTrailingEmptyValueArePreserved() {
        val raw = "WINEESYNC=1 PULSE_LATENCY_MSEC="
        val rows = parseEnvironmentVariables(raw)
        assertEquals(EnvValueKind.CHECKBOX, environmentVariableSpec(rows[0]).kind)
        assertEquals(EnvValueKind.NUMBER, environmentVariableSpec(rows[1]).kind)
        assertEquals(raw, serializeEnvironmentVariables(rows))
    }
}
