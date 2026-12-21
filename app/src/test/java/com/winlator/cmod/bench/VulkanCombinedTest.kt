package com.winlator.cmod.bench

import com.winlator.cmod.ydc.YdcWorkload
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VulkanCombinedTest {
    private fun report(mode: Int, uploads: Int): JSONObject {
        val passes = uploads + uploads / 8
        val bc7 = JSONObject().put("status", "passed").put("passes", passes)
        return JSONObject("""{"ydc":1,"done":true,"stage":"done","error":"","code":0,
            "elapsedMs":30000,"mismatch":4294967295,"tested":64}""")
            .put("mode", mode).put("uploads", uploads).put("revisits", uploads / 8)
            .put("passes", passes).put("verified", passes)
            .put("formats", JSONObject().put("BC7", bc7))
    }

    @Test fun retainedImagesRequireRechecks() {
        val mode = YdcWorkload.TEXTURE_MEMORY
        assertTrue(mode.accepts(report(6, 512)))
        assertFalse(mode.accepts(report(6, 511)))
        assertFalse(mode.accepts(report(6, 512).put("revisits", 0)))
    }

    @Test fun streamingRequiresReplacementAndMixedAlsoRequiresFrames() {
        assertFalse(YdcWorkload.STREAMING.accepts(report(8, 8)))
        assertTrue(YdcWorkload.STREAMING.accepts(report(8, 9)))
        assertFalse(YdcWorkload.STREAMING.accepts(report(8, 9).put("elapsedMs", 29999)))
        assertFalse(YdcWorkload.MIXED.accepts(report(9, 10)))
        assertTrue(YdcWorkload.MIXED.accepts(report(9, 10).put("framesChecked", 10)))
    }

    @Test fun graphicsPressureRequiresFrameForEachStep() {
        val r = report(7, 0).put("option", 2048).put("peak", 2147483648L)
            .put("passes", 16).put("verified", 16)
        assertFalse(YdcWorkload.GRAPHICS_PRESSURE.accepts(r.put("framesChecked", 15)))
        assertTrue(YdcWorkload.GRAPHICS_PRESSURE.accepts(r.put("framesChecked", 16)))
    }
}
