package com.winlator.cmod.session

import android.content.SharedPreferences
import com.winlator.cmod.container.Shortcut

data class SessionLogs(val enabled: Boolean, val wine: Boolean, val channels: String, val box64: Boolean) {
    companion object {
        const val MODE = "logMode"
        const val CUSTOM = "custom"
        const val OFF = "off"
        const val WINE = "logWine"
        const val CHANNELS = "logWineChannels"
        const val BOX64 = "logBox64"

        @JvmStatic
        fun resolve(prefs: SharedPreferences, shortcut: Shortcut?): SessionLogs {
            val channels = prefs.getString("wine_debug_channels", null)
                ?.takeIf { it.isNotBlank() } ?: LaunchEnv.DEFAULT_DEBUG_CHANNELS
            return when (shortcut?.getExtra(MODE)) {
                OFF -> SessionLogs(false, false, "", false)
                CUSTOM -> SessionLogs(true, shortcut.getExtra(WINE, "1") == "1",
                    shortcut.getExtra(CHANNELS, channels), shortcut.getExtra(BOX64, "0") == "1")
                else -> {
                    val wine = prefs.getBoolean("enable_wine_debug", false)
                    val box64 = prefs.getBoolean("enable_box64_logs", false)
                    SessionLogs(wine || box64, wine, channels, box64)
                }
            }
        }
    }

    fun wineDebug(): String = if (wine && channels.isNotBlank()) "+" + channels.replace(",", ",+") else "-all"
}
