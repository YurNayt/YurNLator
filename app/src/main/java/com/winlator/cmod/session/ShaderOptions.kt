package com.winlator.cmod.session

/** Empty shortcut setting inherits the complete container profile. */
data class ShaderOptions(
    val mode: String = "off",
    val threads: Int = 0,
    val limit: Int = 512,
    val background: Boolean = false,
    val lowPriority: Boolean = true,
    val thermal: Boolean = true,
    val protect: Boolean = true,
    val diagnostics: Boolean = false
) {
    fun encode() = listOf(mode, threads, limit, background, lowPriority, thermal, protect, diagnostics).joinToString(",")
    val workers get() = if (threads == 0) (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4) else threads
    val bytes get() = limit * 1048576L

    companion object {
        const val KEY = "shaderProfile"
        val budgets = listOf(256, 512, 1024, 2048, 4096, 8192)
        val counts = listOf(0, 1, 2, 4, 6, 8)
        fun parse(value: String): ShaderOptions {
            val p = value.split(',')
            if (p.size != 8 || p[0] !in listOf("off", "record", "manual", "auto") ||
                p.drop(3).any { it != "true" && it != "false" }) return ShaderOptions()
            return ShaderOptions(p[0], p[1].toIntOrNull()?.takeIf { it in counts } ?: 0,
                p[2].toIntOrNull()?.takeIf { it in budgets } ?: 512, p[3].toBoolean(),
                p[4].toBoolean(), p[5].toBoolean(), p[6].toBoolean(), p[7].toBoolean())
        }
    }
}
