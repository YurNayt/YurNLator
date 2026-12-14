package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.box64.Box64PresetManager

/** Custom slots use the shared prefix-based storage. Built-ins are resolved by Cross86 itself. */
object Cross86Presets {
    const val PREFIX = "cross86"
    const val DEFAULT = "default"
    val builtins = linkedMapOf(DEFAULT to "Default", "performance" to "Performance", "compat" to "Compat", "strict" to "Strict")

    fun values(context: Context, id: String): EnvVars {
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
