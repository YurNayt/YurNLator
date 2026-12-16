package com.winlator.cmod.core

import android.content.Context
import androidx.preference.PreferenceManager
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.box64.Box64PresetManager

/** Custom slots use the shared prefix-based storage. Built-ins are resolved by Cross86 itself. */
object Cross86Presets {
    const val PREFIX = "cross86"
    const val DEFAULT = "default"
    val builtins = linkedMapOf(DEFAULT to "Default", "performance" to "Performance",
        "gamehub" to "GameHub Performance", "compat" to "Compat", "strict" to "Strict")

    private const val PREF_DEFAULT = "cross86_preset"

    @JvmStatic
    fun forNewContainer(context: Context): String {
        val id = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_DEFAULT, DEFAULT) ?: DEFAULT
        if (id in builtins) return id
        return if (id.startsWith(Box64Preset.CUSTOM) && Box64PresetManager.getPreset(PREFIX, context, id) != null)
            id else DEFAULT
    }

    fun setDefault(context: Context, id: String) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_DEFAULT, id).apply()
    }

    fun values(context: Context, id: String): EnvVars {
        // GameHub's game defaults. Cross86 only accepts its own preset IDs.
        if (id == "gamehub") return EnvVars().apply {
            put("CROSS86_PRESET", "performance")
            put("CROSS86_TSO_MODE", "Relaxed")
            put("CROSS86_VECTOR_TSO_MODE", "Relaxed")
            put("CROSS86_X87_PRECISION", "Double")
            put("CROSS86_X87_EXCEPTIONS", "Ignore")
            put("CROSS86_PRECISE_FAULTS", "0")
            put("CROSS86_REPRODUCE_IMUL_PARITY", "0")
            put("CROSS86_SCALE_SMALL_TSC", "1")
        }
        val vars = if (id.startsWith(Box64Preset.CUSTOM))
            Box64PresetManager.getEnvVars(PREFIX, context, id) else EnvVars()
        if (vars.get("CROSS86_PRESET") !in builtins)
            vars.put("CROSS86_PRESET", id.takeIf { it in builtins } ?: DEFAULT)
        return vars
    }

    @JvmStatic
    fun environment(context: Context, id: String, emulator: String): EnvVars =
        values(context, id).apply {
            if (Cross86Runtime.revision(emulator) != "c250de87") remove("CROSS86_USE_HARDWARE_APFLG")
        }
}
