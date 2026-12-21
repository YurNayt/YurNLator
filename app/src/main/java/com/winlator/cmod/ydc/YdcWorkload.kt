package com.winlator.cmod.ydc

import org.json.JSONObject

/** Stable wire IDs shared with tools/ydc-vulkan/probe.c, independent of display order. */
enum class YdcWorkload(val id: Int, val title: String) {
    COMPUTE(0, "Compute"),
    PRESSURE(1, "Memory Pressure"),
    CHURN(2, "Memory Churn"),
    TEXTURE(3, "Texture Stress"),
    DESCRIPTORS(4, "Descriptor Stress"),
    GRAPHICS(5, "Graphics Stress");

    fun accepts(r: JSONObject): Boolean {
        if (r.optInt("mode", 0) != id || r.optInt("ydc") != 1 || !r.optBoolean("done") ||
            r.optString("stage") != "done" || r.optString("error").isNotBlank() ||
            r.optInt("code", -1) != 0 || r.optLong("mismatch") != 4294967295L) return false
        val passes = r.optLong("passes")
        val verified = r.optLong("verified")
        val ms = r.optLong("elapsedMs")
        val peak = r.optLong("peak")
        if (passes <= 0 || verified <= 0) return false
        return when (this) {
            COMPUTE -> r.optLong("bytes") >= 8388608 && ms >= 30000 && passes >= 3 && verified >= 3
            PRESSURE -> passes == 16L && verified == passes && peak >= 2048L * MIB
            CHURN -> ms >= 30000 && passes >= 8 && verified == passes && peak >= 32L * MIB
            TEXTURE -> r.optInt("tested") == 127 && verified == passes && passes >= 7 && ms >= 29995
            DESCRIPTORS -> ms >= 30000 && passes >= 2 && verified == passes * 1024
            GRAPHICS -> ms >= 30000 && r.optInt("tested") == 7 && passes >= 3 && verified == passes
        }
    }

    companion object {
        const val MIB = 1048576L
        fun from(id: Int) = values().firstOrNull { it.id == id } ?: COMPUTE

        fun allowGrowth(available: Long, total: Long, threshold: Long, low: Boolean): Boolean {
            val reserve = maxOf(1024 * MIB, total / 8, 2 * threshold)
            return !low && available >= reserve + 128 * MIB
        }
    }
}
