package com.winlator.cmod.ui.container

internal fun translatorVersions(
    arm64ec: Boolean, emulator: String, crossRevision: String?, fex: String, box: String
): String = when {
    !arm64ec -> "Box64 $box"
    crossRevision != null -> "Cross86 $crossRevision"
    emulator.equals("FEXCore", true) -> "FEXCore $fex"
    else -> "FEXCore $fex\nWOWBox64 $box"
}

internal fun wrapperVersions(wrapper: String, dxvk: String, vkd3d: String, disabled: String): String {
    fun version(name: String, value: String): String {
        if (value.equals("none", true)) return "$name · $disabled"
        return if (value.startsWith(name, true)) value else "$name $value"
    }
    return wrapper.split('+').joinToString("\n") { component ->
        when (component.trim().lowercase()) {
            "dxvk" -> version("DXVK", dxvk)
            "vkd3d" -> version("VKD3D", vkd3d)
            else -> component
        }
    }
}

private val armTag = Regex("""(?i)(?:^|[-_ ])arm64(?:ec)?(?=$|[-_ ()])""")

internal fun wineDisplayName(identifier: String): String =
    identifier.replace(armTag, "").trim().ifBlank { identifier }

internal fun resolutionAspect(pixels: String, displayWidth: Int, displayHeight: Int): String {
    val width = pixels.substringBefore('x').toIntOrNull() ?: return ""
    val height = pixels.substringAfter('x', "").toIntOrNull() ?: return ""
    if (width <= 0 || height <= 0) return ""
    // The resolution picker rounds the display width to the nearest pixel.
    fun matches(w: Int, h: Int, tolerance: Double) =
        kotlin.math.abs(width - height.toDouble() * w / h) <= tolerance
    if (displayWidth > 0 && displayHeight > 0 && matches(displayWidth, displayHeight, .5)) return "fullscreen"
    return when {
        matches(16, 9, 1.0) || pixels == "960x544" -> "16:9"
        matches(4, 3, 1.0) -> "4:3"
        matches(16, 10, 1.0) -> "16:10"
        matches(13, 6, .5) -> "19.5:9"
        matches(20, 9, .5) -> "20:9"
        else -> {
            tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
            val divisor = gcd(width, height)
            "${width / divisor}:${height / divisor}"
        }
    }
}
