package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AvxModeTest {
    @Test fun inheritUnlessOverridden() {
        assertEquals("off", AvxMode.resolve("off", null))
        assertEquals("off", AvxMode.resolve("off", ""))
        assertEquals("on", AvxMode.resolve("on", "inherit"))
        assertEquals("auto", AvxMode.resolve("off", "auto"))
        assertEquals("on", AvxMode.resolve("off", "on"))
    }

    @Test fun autoPreservesPresetAndGameFixes() {
        assertEquals("enableavx", AvxMode.features(false, "auto", "enableavx"))
        assertEquals("-AVX,-FMA3", AvxMode.features(true, "auto", "-AVX,-FMA3"))
        assertEquals("", AvxMode.features(false, "auto", ""))
        assertEquals("off", AvxMode.features(false, "avx", "off"))
    }

    @Test fun fexPreservesOtherHostFeatures() {
        assertEquals("enableavx", AvxMode.features(false, "on", "off"))
        assertEquals("disableavx", AvxMode.features(false, "off", "enableavx"))
        assertEquals("disablesve,enableafp,enableavx",
            AvxMode.features(false, "on", "disablesve,disableavx,enableafp,enableavx"))
        assertEquals("1024", AvxMode.features(false, "off", "1024"))
    }

    @Test fun crossOnlyUsesExclusions() {
        assertEquals("", AvxMode.features(true, "on", "-AVX,-AVX2"))
        assertEquals("-AVX2", AvxMode.features(true, "avx", "-AVX"))
        assertEquals("-FMA3,-AVX", AvxMode.features(true, "off", "-FMA3,-AVX2"))
        assertEquals("-FMA3", AvxMode.features(true, "on", "-avx -FMA3"))
        assertEquals("-AVX", AvxMode.features(true, "off", "Auto"))
        assertEquals("-AVX2", AvxMode.features(true, "avx", "-AVX2"))
    }
}
