package com.winlator.cmod.bench

// SnapshotStateList must be read through its contents, not compared to a regular list.
internal fun List<String>.noBenchVersion() = isEmpty() || "None" in this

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
