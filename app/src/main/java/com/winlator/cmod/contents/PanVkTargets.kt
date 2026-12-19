package com.winlator.cmod.contents

/** Mesa PAN_ARCH, not the package's release number. See zenithblue-oss/panvk-kbase-android/docs/MALI-GPU-ARCHITECTURES.md. */
object PanVkTargets {
    const val FAUX_ID = "panvk-faux123-v2.0.0"
    const val FAUX_SOURCE = "builtin:panvk-faux123"
    const val FAUX_ASSET = "panvk_faux123_universal_v2.0.0.adpkg.zip"
    val fauxModels = listOf("g57", "g77", "g610", "g615", "g710")

    val models = mapOf(
        "g71" to 6, "g72" to 6, "g31" to 7, "g51" to 7, "g52" to 7, "g76" to 7,
        "g57" to 9, "g68" to 9, "g77" to 9, "g78" to 9,
        "g310" to 10, "g510" to 10, "g610" to 10, "g710" to 10,
        "g615" to 11, "g715" to 11, "g620" to 12, "g720" to 12,
        "g625" to 13, "g725" to 13, "g925" to 13, "g1" to 14
    )
    private val chip = Regex("""(?<![a-z0-9])g\d{1,3}(?![0-9])""")
    private val range = Regex("""(?:^|[-_ /])v(\d{1,2})[-–]v?(\d{1,2})(?=$|[-_ /])""")
    private val arch = Regex("""(?:^|[-_ /])v(5|6|7|9|1[0-5])(?=$|[-_ /])""")
    fun model(renderer: String) = chip.find(renderer.lowercase())?.value

    // null means no known conflict. A missing target list is not proof of compatibility.
    fun warningTarget(renderer: String, driver: String, source: String? = null): String? {
        val name = driver.lowercase()
        if (source?.startsWith("builtin:panvk-") != true &&
            listOf("panvk", "panfrost", "kbase", "faux123").none { it in name }) return null
        val gpu = model(renderer)
        val explicit = chip.findAll(name).map { it.value }.filter { it in models }.toSet()
        val generations = arch.findAll(name).map { it.groupValues[1].toInt() }.toMutableSet()
        range.findAll(name).forEach {
            val low = it.groupValues[1].toInt()
            val high = it.groupValues[2].toInt()
            if (low >= 5 && high <= 15) generations.addAll(low..high)
        }
        val targets = when {
            explicit.isNotEmpty() -> explicit
            generations.isNotEmpty() -> return if (models[gpu] in generations) null
                else generations.joinToString(" / ") { "v$it" }
            "faux123" in name || source == FAUX_SOURCE ->
                if ("v0." in name) setOf("g610") else fauxModels.toSet()
            "gunacharanteja" in name || source == "builtin:panvk-gunacharanteja" -> setOf("g615")
            "noysz" in name || source == "builtin:panvk-noysz" -> setOf("g57")
            "26.3.1" in name && ("kbase" in name || "mesa-panvk" in name) ->
                return if (gpu in models && gpu != "g71") null else "v6 / v7 / v9–v14"
            else -> return null
        }
        return if (gpu in targets) null else targets.joinToString(" / ") { it.uppercase() }
    }
}
