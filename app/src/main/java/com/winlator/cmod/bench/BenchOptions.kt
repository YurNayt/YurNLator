package com.winlator.cmod.bench

import org.json.JSONObject
import java.security.MessageDigest

/** Immutable launch overrides for a series. Never interpret arbitrary history keys as desktop entries. */
internal object BenchOptions {
    private val keys = setOf(
        "screenSize", "preload", "displayBackend", "rendererNative", "useDisplayX", "trueDisplayX",
        "displayXPerformanceMode", "displayXPresentAtRefreshRate", "rendererFilterMode", "surfaceFormat",
        "rendererPresentMode", "graphicsDriverConfig", "dxwrapperConfig", "fullscreenStretched",
        "syncCpuTopology", "cpuList", "cpuListWoW64", "forceSsbs", "startupSelection", "envVars",
        "audioDriver", "lc_all", "controlsProfile", "simTouchScreen", "disableMouse", "enableRelativeMouse",
        "sharpnessEffect", "sharpnessLevel", "sharpnessDenoise", "wincomponents",
        "builtinDecoder", "softwareDecoding"
    )

    fun clean(values: Map<String, String>) = values.filter { (key, value) ->
        key in keys && value.none { it == '\n' || it == '\r' || it == '\u0000' }
    }

    fun read(json: JSONObject?): Map<String, String> = if (json == null) emptyMap() else
        clean(json.keys().asSequence().associateWith { json.getString(it) })

    fun fingerprint(values: Map<String, String>): String {
        if (values.isEmpty()) return ""
        val bytes = JSONObject(values.toSortedMap()).toString().toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") {
            (it.toInt() and 255).toString(16).padStart(2, '0')
        }
    }
}
