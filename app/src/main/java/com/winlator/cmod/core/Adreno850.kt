package com.winlator.cmod.core

object Adreno850 {
    const val DRIVER = "dd-turnip-v1.8.0"
    const val LABEL = "DD-Turnip-Emu v1.8.0"
    const val ASSET = "DD-Turnip-Emu-v1.8.0.zip"
    const val SOURCE = "builtin:dd-turnip"

    private val name = Regex("""(?i)\bAdreno\s*(?:\(TM\)\s*)?850(?:v\d+)?\b""")
    private val soc = Regex("""(?i)(?:QTI\s+)?SM8975""")
    private val archive = Regex("""DD-Turnip-Emu-v\d+\.\d+\.\d+\.zip""")

    @JvmStatic fun accepts(asset: String) = archive.matches(asset)

    fun matches(renderer: String, model: String, chip: String, platform: String): Boolean {
        // Older drivers may advertise an 840 on SM8975. KGSL chip IDs are not model numbers.
        val id = chip.trim().lowercase().removePrefix("0x")
        return id == "44051431" || id == 0x44051431.toString() || soc.matches(platform.trim()) ||
            name.containsMatchIn(model) || name.containsMatchIn(renderer)
    }
}
