package com.winlator.cmod.bench

/** Compare the effective values shown by the editor, including fields stored in a shared string. */
internal data class BenchChanges(val values: Map<String, String> = emptyMap(), val count: Int = 0) {
    companion object {
        private val syncKeys = setOf("WINEESYNC", "WINENTSYNC", "PROTON_USE_NTSYNC", "PROTON_NO_ESYNC", "WINEFSYNC")
        private val gpu = mapOf(
            "vulkanVersion" to "1.3", "gpuName" to "Device", "maxDeviceMemory" to "0",
            "bcnEmulation" to "auto", "bcnEmulationType" to "compute", "bcnVersion" to "current",
            "bcnTranscode" to "astc", "bcnQuality" to "auto", "bcnEmulationCache" to "1",
            "presentMode" to "mailbox", "syncFrame" to "0", "disablePresentWait" to "0", "resourceType" to "auto"
        )
        private val dx = mapOf(
            "async" to "0", "asyncCache" to "0", "maxFrameLatency" to "0",
            "framerate" to "0", "maliTweaks" to "1", "vkd3dLevel" to "12_1"
        )

        private fun fields(raw: String, separator: Char): Map<String, String> =
            raw.split(separator).filter { '=' in it }.associate {
                it.substringBefore('=').trim() to it.substringAfter('=').trim()
            }

        private fun differences(key: String, before: String, after: String): Int {
            if (before == after) return 0
            val separator = when (key) {
                "graphicsDriverConfig" -> ';'
                "wincomponents", "dxwrapperConfig" -> ','
                "envVars" -> ' '
                "cpuList", "cpuListWoW64" -> return if (before.split(',').toSet() == after.split(',').toSet()) 0 else 1
                "lc_all" -> return if (before.substringBefore('.') == after.substringBefore('.')) 0 else 1
                else -> return 1
            }
            val old = fields(before, separator)
            val new = fields(after, separator)
            fun value(map: Map<String, String>, field: String): String? {
                val default = when (key) {
                    "graphicsDriverConfig" -> gpu[field]
                    "dxwrapperConfig" -> dx[field]
                    "wincomponents" -> "0"
                    "envVars" -> return map[field] ?: if (field == "WINEESYNC") "1" else null
                    else -> null
                }
                return map[field].orEmpty().ifBlank { default.orEmpty() }
            }
            val changed = (old.keys + new.keys).filter { value(old, it) != value(new, it) }
            if (key != "envVars") return changed.size
            return changed.map {
                when (it) {
                    in syncKeys -> "WINEESYNC"
                    "TU_AUTOTUNE_ALGO" -> "TU_DEBUG"
                    else -> it
                }
            }.distinct().size
        }

        fun from(base: Map<String, String>, edits: Map<String, String>): BenchChanges {
            var count = 0
            val values = edits.filter { (key, value) ->
                val delta = differences(key, base[key].orEmpty(), value)
                if (key != "rendererNative" && key != "useDisplayX") count += delta
                delta > 0
            }.toMutableMap()
            // One renderer selector drives two flags. DisplayX masks the native flag.
            if (base["useDisplayX"] == "1" && "useDisplayX" !in values) values.remove("rendererNative")
            if ("rendererNative" in values || "useDisplayX" in values) count++
            // Without an explicit 32-bit list the launcher inherits the changed 64-bit list.
            if ("cpuList" in values && "cpuListWoW64" !in values) {
                base["cpuListWoW64"]?.let { values["cpuListWoW64"] = it }
            }
            return BenchChanges(values, count)
        }
    }
}
