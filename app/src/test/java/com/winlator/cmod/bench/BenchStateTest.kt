package com.winlator.cmod.bench

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchStateTest {
    @Test fun pendingTestBelongsToTheProcessThatLaunchedIt() {
        val state = BenchState(1, emptyList(), 0, running = true, awaiting = true,
            results = emptyList(), runProcess = "original")
        val restored = BenchState.from(JSONObject(state.toJson().toString()))

        assertFalse(restored.lostRunProcess("original"))
        assertTrue(restored.lostRunProcess("restarted"))
        assertFalse(restored.copy(awaiting = false).lostRunProcess("restarted"))
    }

    @Test fun legacyPendingTestStopsAfterUpgrade() {
        val legacy = BenchState.from(JSONObject("""{"running":true,"awaiting":true}"""))

        assertTrue(legacy.lostRunProcess("new process"))
    }
}
