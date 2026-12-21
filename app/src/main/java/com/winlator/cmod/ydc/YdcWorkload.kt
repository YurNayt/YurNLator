package com.winlator.cmod.ydc

import org.json.JSONObject

/** Stable wire IDs shared with tools/ydc-vulkan/probe.c, independent of display order. */
enum class YdcWorkload(val id: Int, val title: String) {
    COMPUTE(0, "Compute"),
    PRESSURE(1, "Memory Pressure"),
    CHURN(2, "Memory Churn"),
    TEXTURE(3, "Texture Stress"),
    DESCRIPTORS(4, "Descriptor Stress"),
    GRAPHICS(5, "Graphics Stress"),
    TEXTURE_MEMORY(6, "Texture Memory Stress"),
    GRAPHICS_PRESSURE(7, "Graphics + Memory Pressure"),
    STREAMING(8, "Texture Streaming"),
    MIXED(9, "Mixed Stress");

    val pressure get() = this == PRESSURE || this == GRAPHICS_PRESSURE
    val streamed get() = this == TEXTURE_MEMORY || this == STREAMING || this == MIXED

    fun suffix(option: Int) = when {
        pressure && option in limits -> " ${option / 1024} GiB"
        this == TEXTURE && option in 1..7 -> " BC$option"
        else -> ""
    }

    private fun completed(r: JSONObject) = r.optInt("mode", 0) == id && r.optInt("ydc") == 1 &&
        r.optBoolean("done") && r.optString("stage") == "done" && r.optString("error").isBlank() &&
        r.optInt("code", -1) == 0 && r.optLong("mismatch") == 4294967295L

    fun accepts(r: JSONObject): Boolean {
        if (!completed(r)) return false
        val passes = r.optLong("passes")
        val verified = r.optLong("verified")
        val ms = r.optLong("elapsedMs")
        val peak = r.optLong("peak")
        if (passes <= 0 || verified <= 0) return false
        return when (this) {
            COMPUTE -> r.optLong("bytes") >= 8388608 && ms >= 30000 && passes >= 3 && verified >= 3
            PRESSURE, GRAPHICS_PRESSURE -> {
                val limit = r.optInt("option", 2048)
                limit in limits && passes * 128 == limit.toLong() && verified == passes && peak >= limit * MIB &&
                    (this == PRESSURE || r.optLong("framesChecked") == passes)
            }
            CHURN -> ms >= 30000 && passes >= 8 && verified == passes && peak >= 32L * MIB
            TEXTURE_MEMORY, STREAMING, MIXED -> {
                val uploads = r.optLong("uploads")
                val revisits = r.optLong("revisits")
                val bc7 = r.optJSONObject("formats")?.optJSONObject("BC7") ?: return false
                val complete = if (this == TEXTURE_MEMORY) uploads == 512L else uploads > 8 && ms >= 30000
                complete && revisits == uploads / 8 && passes == uploads + revisits && verified == passes &&
                    bc7.optString("status") == "passed" && bc7.optLong("passes") == passes &&
                    r.optInt("tested") == 64 && (this != MIXED || r.optLong("framesChecked") == uploads)
            }
            TEXTURE -> textureStatus(r) == "ok"
            DESCRIPTORS -> ms >= 30000 && passes >= 2 && verified == passes * 1024
            GRAPHICS -> ms >= 30000 && r.optInt("tested") == 7 && passes >= 3 && verified == passes
        }
    }

    companion object {
        val limits = listOf(2048, 4096, 8192)

        fun textureStatus(r: JSONObject): String {
            if (!TEXTURE.completed(r) || r.optLong("verified") != r.optLong("passes")) return "failed"
            val option = r.optInt("option")
            if (option !in 0..7) return "failed"
            val formats = r.optJSONObject("formats")
            if (formats == null) {
                // Older reports only recorded the mask.
                return if (!r.has("option") && r.optInt("tested") == 127 && r.optLong("passes") >= 7 &&
                    r.optLong("elapsedMs") >= 29995) "ok" else "failed"
            }
            var mask = 0
            var count = 0L
            val selected = if (option == 0) 1..7 else option..option
            for (f in selected) {
                val row = formats.optJSONObject("BC$f") ?: return "failed"
                when (row.optString("status")) {
                    "unsupported" -> continue
                    "passed" -> {
                        if (row.optLong("passes") <= 0) return "failed"
                        mask = mask or (1 shl (f - 1))
                        count += row.optLong("passes")
                    }
                    else -> return "failed"
                }
            }
            if (mask != r.optInt("tested") || count != r.optLong("passes")) return "failed"
            return when {
                mask == 0 -> "unsupported"
                Integer.bitCount(mask) < selected.count() -> "partial"
                r.optLong("elapsedMs") < 29995 -> "failed"
                else -> "ok"
            }
        }

        fun formatLine(report: JSONObject, f: Int): String? {
            val row = report.optJSONObject("formats")?.optJSONObject("BC$f") ?: return null
            fun rgba(key: String): String {
                val bits = row.optJSONArray(key) ?: return "?"
                return (0..3).joinToString(", ", "(", ")") { Float.fromBits(bits.optLong(it).toInt()).toString() }
            }
            val status = row.optString("status")
            val pixel = "(${row.optInt("x")}, ${row.optInt("y")}) · errors=${row.optInt("failures")}"
            val detail = when (status) {
                "decode_error" -> "$pixel · RGBA expected=${rgba("expectedBits")} actual=${rgba("actualBits")}"
                "readback_error" -> "$pixel · tag expected=${row.optLong("expectedTag")} actual=${row.optLong("actualTag")}"
                "api_error", "unsupported" -> "VkResult ${row.optInt("code")}"
                else -> "passes=${row.optLong("passes")}"
            }
            return "BC$f · $status · $detail"
        }

        const val MIB = 1048576L
        fun from(id: Int) = values().firstOrNull { it.id == id } ?: COMPUTE

        fun allowGrowth(available: Long, total: Long, threshold: Long, low: Boolean): Boolean {
            val reserve = maxOf(1024 * MIB, total / 8, 2 * threshold)
            return !low && available >= reserve + 128 * MIB
        }
    }
}
