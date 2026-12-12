package com.winlator.cmod.ui.settings

internal enum class DxvkAsyncMode { NONE, ASYNC, GPL_ASYNC }

internal fun dxvkAsyncMode(version: String): DxvkAsyncMode = when {
    version.contains("gplasync", ignoreCase = true) -> DxvkAsyncMode.GPL_ASYNC
    version.contains("async", ignoreCase = true) -> DxvkAsyncMode.ASYNC
    else -> DxvkAsyncMode.NONE
}

internal fun envValue(raw: String, key: String): String? = raw
    .split(' ')
    .firstOrNull { it.startsWith("$key=") }
    ?.substringAfter('=')

internal fun envPut(raw: String, key: String, value: String?): String {
    val prefix = "$key="
    val items = raw.split(' ').filter(String::isNotBlank).filterNot { it.startsWith(prefix) }.toMutableList()
    if (!value.isNullOrBlank()) items.add("$key=${value.replace(" ", "")}")
    return items.joinToString(" ")
}

internal fun newContainerEnvironment(raw: String): String =
    envPut(envPut(raw, "DXVK_HUD", null), "TU_DEBUG", null)

internal val turnipRenderingModes = listOf("None", "Sysmem", "Gmem", "Autotuner Profiled")

internal fun turnipRenderingMode(env: String, inherited: String = ""): String {
    val algorithm = envValue(env, "TU_AUTOTUNE_ALGO") ?: envValue(inherited, "TU_AUTOTUNE_ALGO")
    val flags = (envValue(env, "TU_DEBUG") ?: envValue(inherited, "TU_DEBUG")).orEmpty().lowercase().split(',')
    return when {
        algorithm.equals("profiled", true) -> "Autotuner Profiled"
        "gmem" in flags -> "Gmem"
        "sysmem" in flags -> "Sysmem"
        else -> "None"
    }
}

internal fun withTurnipRenderingMode(env: String, mode: String, inherited: String = ""): String {
    val flags = (envValue(env, "TU_DEBUG") ?: envValue(inherited, "TU_DEBUG")).orEmpty()
        .split(',').filterNot { it.isBlank() || it.equals("gmem", true) || it.equals("sysmem", true) }
    val debug = when (mode) {
        "Gmem" -> flags + "gmem"
        "Sysmem" -> flags + "sysmem"
        else -> flags
    }.joinToString(",")
    val algorithm = if (mode == "Autotuner Profiled") "profiled" else ""
    fun applyOverride(raw: String, key: String, value: String): String {
        val updated = envPut(raw, key, value)
        // An empty shortcut override prevents a value from being inherited from the container.
        return if (value.isEmpty() && !envValue(inherited, key).isNullOrEmpty())
            "${updated} $key=".trimStart()
        else updated
    }
    return applyOverride(applyOverride(env, "TU_DEBUG", debug), "TU_AUTOTUNE_ALGO", algorithm)
}

internal fun isTurnipDriver(version: String): Boolean {
    val value = version.lowercase()
    return value.contains("turnip") || value.startsWith("tu-") || value.startsWith("mesa-turnip")
}
