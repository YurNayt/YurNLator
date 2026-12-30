package com.winlator.cmod.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun panVkFlagsUseOnlyDriverBooleanValues() {
        for (name in listOf("PANVK_YDC_MEMORY21", "PANVK_YDC_WLS", "YDC_VK_DEEP", "PANVK_YDC_FS_SYNC")) {
            for (value in listOf("0", "1")) {
                val spec = environmentVariableSpec(EditableEnvVariable(name, value))
                assertEquals(EnvValueKind.CHECKBOX, spec.kind)
                assertEquals(listOf("0", "1"), spec.options)
            }
        }
    }

    @Test fun panVkCountsAndModesStayEditableEvenAtZeroOrOne() {
        for (value in listOf("0", "1", "16384", "")) {
            for (name in listOf("PANVK_KBASE_HEAP_RENEW_WORK", "PANVK_MEM_LOG_MS", "YDC_MAX_MIB")) {
                val spec = environmentVariableSpec(EditableEnvVariable(name, value))
                assertEquals(EnvValueKind.NUMBER, spec.kind)
                assertFalse(spec.hasToggle)
            }
        }
        for (value in listOf("0", "1", "off")) {
            val spec = environmentVariableSpec(EditableEnvVariable("PANVK_YDC_TLS_CACHE_MB", value))
            assertEquals(EnvValueKind.TEXT, spec.kind)
            assertFalse(spec.hasToggle)
        }
    }

    @Test fun customFlagsKeepTheirEncoding() {
        assertEquals(listOf("false", "true"), environmentVariableSpec(EditableEnvVariable("CUSTOM", "TRUE")).options)
        assertEquals(listOf("0", "1"), environmentVariableSpec(EditableEnvVariable("CUSTOM", "0")).options)
        assertFalse(environmentVariableSpec(EditableEnvVariable("CUSTOM", "128")).hasToggle)
    }
}
