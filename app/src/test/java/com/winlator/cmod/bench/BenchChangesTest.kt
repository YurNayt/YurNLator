package com.winlator.cmod.bench

import org.junit.Assert.assertEquals
import org.junit.Test

class BenchChangesTest {
    @Test fun revertedValueDropsItsOverrideAndKeepsOtherChanges() {
        val base = mapOf("screenSize" to "1920x1080", "fullscreenStretched" to "1")
        val two = BenchChanges.from(base, mapOf("screenSize" to "1280x720", "fullscreenStretched" to "0"))
        assertEquals(2, two.count)
        val one = BenchChanges.from(base, two.values + ("fullscreenStretched" to "1"))
        assertEquals(BenchChanges(mapOf("screenSize" to "1280x720"), 1), one)
        assertEquals(BenchChanges(), BenchChanges.from(base, one.values + ("screenSize" to "1920x1080")))
    }

    @Test fun nestedFieldsUseTheirUiDefaults() {
        fun gpu(raw: String) = BenchChanges.from(mapOf("graphicsDriverConfig" to "gpuName=Test"),
            mapOf("graphicsDriverConfig" to raw))
        assertEquals(2, gpu("gpuName=Test;syncFrame=1;resourceType=ahb").count)
        assertEquals(1, gpu("resourceType=ahb;gpuName=Test;syncFrame=0").count)
        assertEquals(BenchChanges(), gpu("syncFrame=0;resourceType=auto;gpuName=Test"))
        assertEquals(BenchChanges(), BenchChanges.from(emptyMap(),
            mapOf("dxwrapperConfig" to "async=0,maliTweaks=1,vkd3dLevel=12_1", "wincomponents" to "d3d=0")))
    }

    @Test fun rendererIsOneSelectionEvenWhenBothFlagsChange() {
        val base = mapOf("rendererNative" to "1", "useDisplayX" to "0")
        assertEquals(1, BenchChanges.from(base, mapOf("rendererNative" to "0", "useDisplayX" to "1")).count)
        assertEquals(BenchChanges(), BenchChanges.from(base, base))
    }

    @Test fun oneSelectorMayWriteMultipleValues() {
        val base = mapOf("cpuList" to "0,1", "cpuListWoW64" to "0,1")
        val cpu = BenchChanges.from(base, mapOf("cpuList" to "1"))
        assertEquals(1, cpu.count)
        assertEquals("0,1", cpu.values["cpuListWoW64"])
        assertEquals(BenchChanges(), BenchChanges.from(base, cpu.values + ("cpuList" to "0,1")))
        val sync = BenchChanges.from(base, mapOf("envVars" to "WINEESYNC=1 WINENTSYNC=1 PROTON_USE_NTSYNC=1"))
        assertEquals(1, sync.count)
        assertEquals(BenchChanges(), BenchChanges.from(base, mapOf("envVars" to "WINEESYNC=1")))
    }

    @Test fun reorderingEnvironmentOrCoresDoesNotCount() {
        val base = mapOf("envVars" to "A=x B=y", "cpuList" to "1,2")
        assertEquals(BenchChanges(), BenchChanges.from(base,
            mapOf("envVars" to "B=y A=x", "cpuList" to "2,1")))
    }
}
