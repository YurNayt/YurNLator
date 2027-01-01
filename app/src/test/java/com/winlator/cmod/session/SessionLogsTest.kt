package com.winlator.cmod.session

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SessionLogsTest {
    private fun legacy(box: Boolean, components: String) = SessionLogs.fromJson(
        JSONObject().put(SessionLogs.MODE, true).put(SessionLogs.BOX64, box)
            .put(SessionLogs.COMPONENTS, components)
    )

    @Test fun oldBoxDefaultsRespectExplicitOverrides() {
        val logs = legacy(true, "BOX64_LOG:2,LOGCAT_LEVEL:W")
        assertTrue(logs.componentsEnabled)
        assertTrue(logs.box64)
        assertEquals("2", SessionLogs.componentValues(logs.components)["BOX64_LOG"])
        assertEquals("1", SessionLogs.componentValues(logs.components)["BOX64_DYNAREC_MISSING"])
        assertEquals(logs, SessionLogs.fromJson(logs.toJson()))
    }

    @Test fun oldDisabledBoxDoesNotStartTracingAlongsideDxvk() {
        val logs = legacy(false, "BOX64_TRACE:1,DXVK_LOG_LEVEL:debug")
        assertTrue(logs.componentsEnabled)
        assertFalse(logs.box64)
        assertEquals("DXVK_LOG_LEVEL:debug", logs.components)
    }

    @Test fun disablingComponentsKeepsChoicesAndLogcatIndependent() {
        val logs = legacy(true, "YDC_PANVK_MEMORY:1,LOGCAT_LEVEL:E").copy(system = true)
        val off = SessionLogs.fromJson(logs.copy(componentsEnabled = false).toJson())
        assertFalse(off.box64)
        assertFalse(off.panvkMemory())
        assertTrue(off.system)
        assertEquals("E", off.logcatLevel())
        assertEquals("0", off.shortcutExtras()[SessionLogs.COMPONENTS_ENABLED])
        assertEquals(logs, off.copy(componentsEnabled = true))
        assertTrue(logs.panvkMemory())
    }

    @Test fun xplusRequiresActiveComponentLogging() {
        val logs = legacy(false, "YDC_XPLUS:1")
        assertTrue(SessionLogs.fromJson(logs.toJson()).xplus())
        assertFalse(logs.copy(enabled = false).xplus())
        assertFalse(logs.copy(componentsEnabled = false).xplus())
        assertFalse(legacy(false, "YDC_XPLUS:0").xplus())
    }

    @Test fun selectingOneBoxChannelDoesNotAddLegacyDefaults() {
        val logs = legacy(false, "LOGCAT_LEVEL:D")
        assertFalse(logs.componentsEnabled)
        val one = logs.copy(componentsEnabled = true, components = "BOX64_SHOWBT:1")
        assertEquals(one, SessionLogs.fromJson(one.toJson()))
        assertEquals("BOX64_SHOWBT:1", one.shortcutExtras()[SessionLogs.COMPONENTS])
    }
}
