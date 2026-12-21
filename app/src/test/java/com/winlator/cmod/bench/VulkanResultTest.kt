package com.winlator.cmod.bench

import com.winlator.cmod.ydc.YdcVulkan
import com.winlator.cmod.ydc.YdcWorkload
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

    @Test fun memoryGuardKeepsReserveAndHonorsAndroidLowMemory() {
        val mb = YdcWorkload.MIB
        assertTrue(YdcWorkload.allowGrowth(1664*mb, 12288*mb, 500*mb, false))
        assertFalse(YdcWorkload.allowGrowth(1663*mb, 12288*mb, 500*mb, false))
        assertFalse(YdcWorkload.allowGrowth(1664*mb, 12288*mb, 500*mb, true))
        assertFalse(YdcWorkload.allowGrowth(1664*mb, 12288*mb, 800*mb, false))
        assertFalse(YdcWorkload.allowGrowth(1024*mb, 4096*mb, 200*mb, false))
    }

    @Test fun workloadsHaveIndependentSuccessCriteria() {
        val pressure = report().put("mode", 1).put("peak", 2147483648L).put("verified", 16).put("passes", 16)
        assertTrue(YdcWorkload.PRESSURE.accepts(pressure))
        assertFalse(YdcWorkload.PRESSURE.accepts(pressure.put("verified", 15)))
        val churn = report().put("mode", 2).put("peak", 33554432L).put("verified", 100)
        assertTrue(YdcWorkload.CHURN.accepts(churn))
        assertFalse(YdcWorkload.PRESSURE.accepts(churn))
        val texture = report().put("mode", 3).put("tested", 127).put("verified", 100)
        assertTrue(YdcWorkload.TEXTURE.accepts(texture))
        assertFalse(YdcWorkload.TEXTURE.accepts(texture.put("tested", 63)))
        val descriptors = report().put("mode", 4).put("verified", 102400)
        assertTrue(YdcWorkload.DESCRIPTORS.accepts(descriptors))
        assertFalse(YdcWorkload.DESCRIPTORS.accepts(descriptors.put("verified", 102399)))
        val graphics = report().put("mode", 5).put("tested", 7).put("verified", 100)
        assertTrue(YdcWorkload.GRAPHICS.accepts(graphics))
        assertFalse(YdcWorkload.GRAPHICS.accepts(graphics.put("tested", 3)))
    }

    @Test fun workloadAndCheckpointSurviveRestart() {
        val original = Combo("driver", "GPU", "", "Box64", "1", Combo.VULKAN,
            workload = YdcWorkload.GRAPHICS, reportId = 1234567890123L)
        val restored = Combo.from(JSONObject(original.toJson().toString()))
        assertTrue(restored.workload == YdcWorkload.GRAPHICS && restored.reportId == original.reportId)
        assertFalse(original.key == original.copy(workload = YdcWorkload.TEXTURE).key)
        assertTrue(Combo.from(JSONObject()).workload == YdcWorkload.COMPUTE)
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
