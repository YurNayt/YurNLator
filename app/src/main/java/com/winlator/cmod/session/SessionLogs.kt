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
        const val SYSTEM_PREF = "enable_system_logs"

        val DISABLED = SessionLogs(false, false, LaunchEnv.DEFAULT_DEBUG_CHANNELS, false, false)

        fun global(prefs: SharedPreferences): SessionLogs {
            val wine = prefs.getBoolean("enable_wine_debug", false)
            val box64 = prefs.getBoolean("enable_box64_logs", false)
            val system = prefs.getBoolean(SYSTEM_PREF, false)
            val channels = prefs.getString("wine_debug_channels", null)
                ?.takeIf { it.isNotBlank() } ?: LaunchEnv.DEFAULT_DEBUG_CHANNELS
            return SessionLogs(wine || box64 || system, wine, channels, box64, system)
        }

        fun custom(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs = SessionLogs(
            true,
            shortcut?.getExtra(WINE, "1") != "0",
            shortcut?.getExtra(CHANNELS)?.takeIf { it.isNotBlank() } ?: global(prefs).channels,
            shortcut?.getExtra(BOX64) == "1",
            shortcut?.getExtra(SYSTEM) == "1",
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
            json.optBoolean(BOX64), json.optBoolean(SYSTEM),
        )
    }

    fun toJson(): JSONObject = JSONObject().put(MODE, enabled).put(WINE, wine)
        .put(CHANNELS, channels).put(BOX64, box64).put(SYSTEM, system)

    fun shortcutExtras(): Map<String, String> = mapOf(
        MODE to if (enabled) CUSTOM else OFF,
        WINE to if (wine) "1" else "0",
        CHANNELS to channels,
        BOX64 to if (box64) "1" else "0",
        SYSTEM to if (system) "1" else "0",
    )

    fun wineDebug(): String = if (wine && channels.isNotBlank()) "+" + channels.replace(",", ",+") else "-all"
}
