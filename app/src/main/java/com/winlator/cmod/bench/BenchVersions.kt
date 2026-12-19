package com.winlator.cmod.bench

// SnapshotStateList must be read through its contents, not compared to a regular list.
internal fun List<String>.noBenchVersion() = isEmpty() || "None" in this

internal fun List<String>.benchVersionSummary(none: String): String =
    filterNot { it.equals("None", true) }.joinToString(" · ").ifBlank { none }

internal fun MutableList<String>.selectBenchVersion(version: String, single: Boolean) {
    if (version == "None" || single) {
        clear()
        add(version)
    } else {
        remove("None")
        if (!remove(version)) add(version)
    }
}

// In YurNBench a layer selects a test. In game and cube mode "None" inherits the container.
internal fun List<String>.benchVersions(synthetic: Boolean, containerVersion: String): List<String> =
    if (synthetic) filterNot { it.equals("None", true) }.distinct()
    else map { if (it == "None") containerVersion else it }.distinct()

// VKD3D uses DXGI even without a DX11 run. Avoid legacy DXVK 1.x for D3D12 presentation.
internal fun benchDxgi(containerVersion: String, arm64: Boolean): String {
    val version = containerVersion.trim().removePrefix("v")
    if (version.isNotEmpty() && !version.equals("None", true) && !version.startsWith("1.")) return containerVersion
    return if (arm64) "2.3.1-arm64ec-gplasync" else "2.3.1"
}
