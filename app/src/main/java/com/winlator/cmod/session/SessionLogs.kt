package com.winlator.cmod.session

import android.content.SharedPreferences
import com.winlator.cmod.container.Shortcut
import org.json.JSONObject

data class SessionLogs(
    val enabled: Boolean,
    val wine: Boolean,
    val channels: String,
    val box64: Boolean,
    val system: Boolean,
    val components: String = "",
) {
    companion object {
        const val MODE = "logMode"
        const val CUSTOM = "custom"
        const val GLOBAL = "global"
        const val OFF = "off"
        const val WINE = "logWine"
        const val CHANNELS = "logWineChannels"
        const val BOX64 = "logBox64"
        const val SYSTEM = "logSystem"
        const val COMPONENTS = "logComponents"
        const val SYSTEM_PREF = "enable_system_logs"

        val DISABLED = SessionLogs(false, false, LaunchEnv.DEFAULT_DEBUG_CHANNELS, false, false)

        fun componentValues(encoded: String) = encoded.split(',').filter { ':' in it }
            .associate { it.substringBefore(':') to it.substringAfter(':') }

        fun hasIndependentLogs(encoded: String) = encoded.split(',').any {
            ':' in it && !it.startsWith("BOX64_") && !it.startsWith("LOGCAT_")
        }

        fun global(prefs: SharedPreferences): SessionLogs {
            val wine = prefs.getBoolean("enable_wine_debug", false)
            val box64 = prefs.getBoolean("enable_box64_logs", false)
            val system = prefs.getBoolean(SYSTEM_PREF, false)
            val channels = prefs.getString("wine_debug_channels", null)
                ?.takeIf { it.isNotBlank() } ?: LaunchEnv.DEFAULT_DEBUG_CHANNELS
            val components = prefs.getString(COMPONENTS, "").orEmpty()
            val active = hasIndependentLogs(components)
            return SessionLogs(wine || box64 || system || active, wine, channels, box64, system, components)
        }

        fun custom(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs = SessionLogs(
            true,
            shortcut?.getExtra(WINE, "1") != "0",
            shortcut?.getExtra(CHANNELS)?.takeIf { it.isNotBlank() } ?: global(prefs).channels,
            shortcut?.getExtra(BOX64) == "1",
            shortcut?.getExtra(SYSTEM) == "1",
            shortcut?.getExtra(COMPONENTS).orEmpty(),
        )

        @JvmStatic
        fun resolve(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs {
            if (shortcut == null) return global(prefs)
            return when (shortcut.getExtra(MODE)) {
                CUSTOM -> custom(prefs, shortcut)
                GLOBAL -> global(prefs)
                else -> DISABLED
            }
        }

        fun fromJson(json: JSONObject?): SessionLogs = if (json == null) DISABLED else SessionLogs(
            json.optBoolean(MODE), json.optBoolean(WINE),
            json.optString(CHANNELS, LaunchEnv.DEFAULT_DEBUG_CHANNELS),
            json.optBoolean(BOX64), json.optBoolean(SYSTEM), json.optString(COMPONENTS),
        )
    }

    fun toJson(): JSONObject = JSONObject().put(MODE, enabled).put(WINE, wine)
        .put(CHANNELS, channels).put(BOX64, box64).put(SYSTEM, system).put(COMPONENTS, components)

    fun shortcutExtras(): Map<String, String> = mapOf(
        MODE to if (enabled) CUSTOM else OFF,
        WINE to if (wine) "1" else "0",
        CHANNELS to channels,
        BOX64 to if (box64) "1" else "0",
        SYSTEM to if (system) "1" else "0",
        COMPONENTS to components,
    )

    fun panvkMemory() = enabled && componentValues(components)[PanvkMemory.SETTING] == "1"

    fun logcatLevel() = componentValues(components)["LOGCAT_LEVEL"]
        ?.takeIf { it.length == 1 && it[0] in "VDIWEF" } ?: "V"

    fun wineDebug(): String {
        if (!enabled || !wine || channels.isBlank()) return "-all"
        val selected = channels.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val (levels, names) = selected.partition { it in setOf("err", "warn", "fixme", "trace") }
        return (listOf("-all") + levels.map { "$it+all" } + names.map { "+$it" }).joinToString(",")
    }
}
