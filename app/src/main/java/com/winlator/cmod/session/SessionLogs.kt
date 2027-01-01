package com.winlator.cmod.session

import android.content.SharedPreferences
import com.winlator.cmod.container.Shortcut
import org.json.JSONObject

data class SessionLogs(
    val enabled: Boolean,
    val wine: Boolean,
    val channels: String,
    val componentsEnabled: Boolean,
    val system: Boolean,
    val components: String = "",
) {
    companion object {
        const val XPLUS = "YDC_XPLUS"
        const val MODE = "logMode"
        const val CUSTOM = "custom"
        const val GLOBAL = "global"
        const val OFF = "off"
        const val WINE = "logWine"
        const val CHANNELS = "logWineChannels"
        const val BOX64 = "logBox64"
        const val SYSTEM = "logSystem"
        const val COMPONENTS_ENABLED = "logComponentsEnabled"
        const val COMPONENTS = "logComponents"
        const val SYSTEM_PREF = "enable_system_logs"

        val DISABLED = SessionLogs(false, false, LaunchEnv.DEFAULT_DEBUG_CHANNELS, false, false)

        fun componentValues(encoded: String) = encoded.split(',').filter { ':' in it }
            .associate { it.substringBefore(':') to it.substringAfter(':') }

        fun encode(values: Map<String, String>) = values.entries.joinToString(",") { "${it.key}:${it.value}" }

        // Old profiles used a Box64 switch that supplied two implicit defaults. Keep explicit
        // overrides and never activate dormant Box64 channels just because another log was on.
        private fun readComponents(encoded: String, enabled: Boolean?, box64: Boolean): Pair<Boolean, String> {
            if (enabled != null) return enabled to encoded
            val values = componentValues(encoded).toMutableMap()
            val active = box64 || values.keys.any { !it.startsWith("BOX64_") && !it.startsWith("LOGCAT_") }
            if (box64) {
                values.putIfAbsent("BOX64_LOG", "1")
                values.putIfAbsent("BOX64_DYNAREC_MISSING", "1")
            } else if (active) {
                values.keys.removeAll { it.startsWith("BOX64_") }
            }
            return active to encode(values)
        }

        fun global(prefs: SharedPreferences): SessionLogs {
            val wine = prefs.getBoolean("enable_wine_debug", false)
            val box64 = prefs.getBoolean("enable_box64_logs", false)
            val system = prefs.getBoolean(SYSTEM_PREF, false)
            val channels = prefs.getString("wine_debug_channels", null)
                ?.takeIf { it.isNotBlank() } ?: LaunchEnv.DEFAULT_DEBUG_CHANNELS
            val (active, components) = readComponents(
                prefs.getString(COMPONENTS, "").orEmpty(),
                if (prefs.contains(COMPONENTS_ENABLED)) prefs.getBoolean(COMPONENTS_ENABLED, false) else null,
                box64
            )
            return SessionLogs(wine || system || active, wine, channels, active, system, components)
        }

        fun custom(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs {
            val (active, components) = readComponents(
                shortcut?.getExtra(COMPONENTS).orEmpty(),
                shortcut?.getExtra(COMPONENTS_ENABLED)?.takeIf { it.isNotBlank() }?.let { it == "1" },
                shortcut?.getExtra(BOX64) == "1"
            )
            return SessionLogs(
                true, shortcut?.getExtra(WINE, "1") != "0",
                shortcut?.getExtra(CHANNELS)?.takeIf { it.isNotBlank() } ?: global(prefs).channels,
                active, shortcut?.getExtra(SYSTEM) == "1", components
            )
        }

        @JvmStatic
        fun resolve(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs {
            if (shortcut == null) return global(prefs)
            return when (shortcut.getExtra(MODE)) {
                CUSTOM -> custom(prefs, shortcut)
                GLOBAL -> global(prefs)
                else -> DISABLED
            }
        }

        fun fromJson(json: JSONObject?): SessionLogs {
            if (json == null) return DISABLED
            val (active, components) = readComponents(
                json.optString(COMPONENTS),
                if (json.has(COMPONENTS_ENABLED)) json.optBoolean(COMPONENTS_ENABLED) else null,
                json.optBoolean(BOX64)
            )
            return SessionLogs(json.optBoolean(MODE), json.optBoolean(WINE), json.optString(CHANNELS),
                active, json.optBoolean(SYSTEM), components)
        }
    }

    val box64: Boolean
        get() = enabled && componentsEnabled && componentValues(components).keys.any { it.startsWith("BOX64_") }

    fun toJson(): JSONObject = JSONObject().put(MODE, enabled).put(WINE, wine)
        .put(CHANNELS, channels).put(BOX64, box64).put(SYSTEM, system)
        .put(COMPONENTS_ENABLED, componentsEnabled).put(COMPONENTS, components)

    fun shortcutExtras(): Map<String, String> = mapOf(
        MODE to if (enabled) CUSTOM else OFF,
        WINE to if (wine) "1" else "0",
        CHANNELS to channels,
        BOX64 to if (box64) "1" else "0",
        SYSTEM to if (system) "1" else "0",
        COMPONENTS_ENABLED to if (componentsEnabled) "1" else "0",
        COMPONENTS to components,
    )

    fun panvkMemory() = enabled && componentsEnabled && componentValues(components)[PanvkMemory.SETTING] == "1"

    fun xplus() = enabled && componentsEnabled && componentValues(components)[XPLUS] == "1"

    fun frameColors() = enabled && componentsEnabled && componentValues(components)[FrameDiagnostics.SETTING] == "1"

    fun logcatLevel() = componentValues(components)["LOGCAT_LEVEL"]
        ?.takeIf { it.length == 1 && it[0] in "VDIWEF" } ?: "V"

    fun wineDebug(): String {
        if (!enabled || !wine || channels.isBlank()) return "-all"
        val selected = channels.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val (levels, names) = selected.partition { it in setOf("err", "warn", "fixme", "trace") }
        return (listOf("-all") + levels.map { "$it+all" } + names.map { "+$it" }).joinToString(",")
    }
}
