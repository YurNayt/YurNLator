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
