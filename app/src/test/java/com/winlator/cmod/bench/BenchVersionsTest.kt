package com.winlator.cmod.bench

import org.junit.Assert.*
import org.junit.Test

class BenchVersionsTest {
    @Test fun summaryKeepsAllSelectedBuildsAndUsesPlaceholderForNone() {
        assertEquals("—", emptyList<String>().benchVersionSummary("—"))
        assertEquals("—", listOf("None").benchVersionSummary("—"))
        assertEquals("3.1.1-1-gplasync-arm64ec · 2.4.1",
            listOf("3.1.1-1-gplasync-arm64ec", "2.4.1").benchVersionSummary("—"))
    }

    @Test fun dx12PresentationUsesModernDxgiWithoutChangingTheTestSelection() {
        assertEquals("2.3.1-arm64ec-gplasync", benchDxgi("1.10.3", true))
        assertEquals("2.3.1", benchDxgi("None", false))
        assertEquals("2.3.1", benchDxgi("v1.11.1-sarek", false))
        assertEquals("v3.1.1", benchDxgi("v3.1.1", true))
    }

    @Test fun dx12OnlyDoesNotScheduleContainerDxvk() {
        val dxvk = mutableListOf("2.4.1", "2.5")
        dxvk.selectBenchVersion("None", false)
        assertTrue(dxvk.noBenchVersion())
        assertTrue(dxvk.benchVersions(true, "2.4.1").isEmpty())
        assertEquals(listOf("3.0"), listOf("3.0").benchVersions(true, "2.14"))
    }

    @Test fun lastDeselectionHighlightsNoneAndSkipsTest() {
        val versions = mutableListOf("None")
        versions.selectBenchVersion("2.14", false)
        assertFalse(versions.noBenchVersion())
        versions.selectBenchVersion("2.14", false)
        assertTrue(versions.noBenchVersion())
        assertTrue(versions.benchVersions(true, "2.14").isEmpty())
    }

    @Test fun dx11OnlyAndMultipleVersions() {
        val versions = mutableListOf("None")
        versions.selectBenchVersion("2.4", false)
        versions.selectBenchVersion("2.5", false)
        assertEquals(listOf("2.4", "2.5"), versions.benchVersions(true, "2.3"))
        assertTrue(listOf("None").benchVersions(true, "2.14").isEmpty())
    }

    @Test fun liveModesRetainContainerFallbackAndSingleChoice() {
        val versions = mutableListOf("None")
        assertEquals(listOf("2.4"), versions.benchVersions(false, "2.4"))
        versions.selectBenchVersion("2.5", true)
        versions.selectBenchVersion("2.6", true)
        assertEquals(listOf("2.6"), versions.benchVersions(false, "2.4"))
    }
}
