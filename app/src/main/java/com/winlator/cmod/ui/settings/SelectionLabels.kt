package com.winlator.cmod.ui.settings

/** Only collapsed rows use these names. Picker labels and saved IDs stay intact. */
internal fun presetLabel(id: String, name: String): String = when (id.uppercase()) {
    "STABILITY" -> "Stability"
    "COMPATIBILITY" -> "Compatibility"
    "INTERMEDIATE" -> "Intermediate"
    "PERFORMANCE" -> "Performance"
    "PERFORMANCE_TSO" -> "Performance(TSO)"
    "PERFORMANCE_X87_OFF" -> "Performance(x87)"
    "PERFORMANCE_MALI" -> "Performance Mali"
    "EXTREME" -> "Extreme"
    "EXTREME_2" -> "Extreme 2"
    "EXTREME_WN" -> "Extreme wn"
    "EXTREME_TSO" -> "Extreme(TSO) wn"
    "EXTREME_GN" -> "Extreme gn"
    "GAMEHUB" -> "GH Performance"
    else -> name
}

internal fun choiceLabel(label: String, raw: String, translated: String): String = when {
    raw == "Wayland (experimental)" -> "Wayland"
    label == "Startup Selection" || label == "BCn layer (Winlator Mali)" -> translated.substringBefore('(').trimEnd()
    label == "Gamepad API" -> when (raw) {
        "XInput" -> "XInput"
        "DirectInput", "dinput" -> "DInput"
        "XInput + DirectInput" -> "XInput+DInput"
        "PC (keyboard + mouse)" -> "PC"
        else -> translated
    }
    else -> translated
}
