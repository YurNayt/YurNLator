package com.winlator.cmod.core

import org.junit.Assert.*
import org.junit.Test

class Adreno850Test {
    @Test fun hardware() {
        assertTrue(Adreno850.matches("Adreno (TM) 850", "", "", ""))
        assertTrue(Adreno850.matches("", "Adreno850v2", "", ""))
        assertTrue(Adreno850.matches("Adreno 840", "", "", "QTI SM8975"))
        assertTrue(Adreno850.matches("", "", "0x44051431", ""))
        assertTrue(Adreno850.matches("", "", "44051431", ""))
        assertTrue(Adreno850.matches("", "", 0x44051431.toString(), ""))
        assertFalse(Adreno850.matches("Mali-G850", "", "850", ""))
        assertFalse(Adreno850.matches("Adreno 8500", "", "0x44041430", "SM89750"))
        assertFalse(Adreno850.matches("Adreno 840", "", "0x44050a31", "SM8850"))
    }

    @Test fun androidPackages() {
        assertTrue(Adreno850.accepts(Adreno850.ASSET))
        assertTrue(Adreno850.accepts("DD-Turnip-Emu-v1.10.2.zip"))
        assertFalse(Adreno850.accepts("DD-Turnip-v1.8.0.zip"))
        assertFalse(Adreno850.accepts("DD-Turnip-Emu-v1.8.0.zip.sha256"))
        assertEquals("DD v1.8.0", DriverNames.selection(Adreno850.LABEL))
        assertEquals("DD v1.8.0", DriverNames.selection(Adreno850.ASSET.removeSuffix(".zip")))
    }
}
