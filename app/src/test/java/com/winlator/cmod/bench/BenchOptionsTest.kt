package com.winlator.cmod.bench

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BenchOptionsTest {
    @Test fun stableHistoryAndSafeKeys() {
        val edits = mapOf("screenSize" to "1280x720", "envVars" to "TU_DEBUG=sysmem")
        assertEquals(edits, BenchOptions.read(JSONObject(edits)))
        assertEquals("", BenchOptions.fingerprint(BenchOptions.read(null)))
        assertEquals(BenchOptions.fingerprint(edits), BenchOptions.fingerprint(edits.toList().reversed().toMap()))
        assertNotEquals(BenchOptions.fingerprint(edits), BenchOptions.fingerprint(edits - "screenSize"))
        assertTrue(BenchOptions.clean(mapOf("Exec" to "foo", "envVars" to "a\nExec=bad", "driver" to "other")).isEmpty())
    }
}
