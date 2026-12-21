package com.winlator.cmod.bench

import com.winlator.cmod.ydc.YdcVulkan
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VulkanResultTest {
    private fun report() = JSONObject("""{"ydc":1,"done":true,"stage":"done","error":"","code":0,
        "elapsedMs":30000,"bytes":8388608,"passes":100,"verified":3,"mismatch":4294967295}""")

    @Test fun requiresCompleteReadback() {
        assertTrue(YdcVulkan.passed(report()))
        assertFalse(YdcVulkan.passed(report().put("verified", 2)))
        assertFalse(YdcVulkan.passed(report().put("elapsedMs", 29999)))
        assertFalse(YdcVulkan.passed(report().put("mismatch", 0)))
        assertFalse(YdcVulkan.passed(report().put("error", "VK_ERROR_DEVICE_LOST")))
        assertFalse(YdcVulkan.passed(JSONObject()))
    }

    @Test fun successfulComputeRunDoesNotRequireFrameTimings() {
        val combo = Combo("driver", "GPU", "", "Box64", "1", Combo.VULKAN)
        val saved = JSONObject().put("combo", combo.toJson()).put("status", "ok")
            .put("telemetry", JSONObject().put("vulkan", report()))
        val restored = RunResult.from(saved)
        assertTrue(restored.combo.vulkan)
        assertTrue(restored.ok)
        assertFalse(RunResult.from(saved.put("combo", combo.copy(api = Combo.API11).toJson())).ok)
    }
}
