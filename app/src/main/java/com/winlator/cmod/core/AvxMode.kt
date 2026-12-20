package com.winlator.cmod.core

/** Preferences stay separate from the presets, so Auto can restore the original feature list. */
object AvxMode {
    const val FEX = "fexAvx"
    const val CROSS = "cross86Avx"
    const val AUTO = "auto"
    const val INHERIT = "inherit"
    const val ON = "on"
    const val OFF = "off"
    const val AVX_ONLY = "avx"

    @JvmStatic
    fun resolve(container: String, shortcut: String?): String =
        shortcut?.takeUnless { it.isBlank() || it == INHERIT } ?: container

    /** Cross86 exposes AVX/AVX2 by default. Its guest mask only accepts exclusions. */
    @JvmStatic
    fun features(cross: Boolean, mode: String, original: String): String {
        if (mode != ON && mode != OFF && !(cross && mode == AVX_ONLY)) return original
        if (cross) {
            val tokens = original.split(Regex("[,\\s]+")).filterNot {
                it.isEmpty() || it.equals("auto", true) ||
                    it.trimStart('-', '+').lowercase() in setOf("avx", "avx2")
            }.toMutableList()
            if (mode == OFF) tokens.add("-AVX")
            if (mode == AVX_ONLY) tokens.add("-AVX2")
            return tokens.joinToString(",")
        }
        // Numeric HostFeatures masks use version-specific bits. Don't reinterpret an imported mask.
        if (original.trimStart().firstOrNull()?.isDigit() == true) return original
        val tokens = original.split(',').map { it.trim() }.filterNot {
            it.lowercase() in setOf("", "off", "enableavx", "disableavx")
        }
        return (tokens + if (mode == ON) "enableavx" else "disableavx").joinToString(",")
    }
}
