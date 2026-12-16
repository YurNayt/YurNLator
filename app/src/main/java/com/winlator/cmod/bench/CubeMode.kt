package com.winlator.cmod.bench

/** AIO 2.3.1 accepts these arguments on both x86 and x64. */
internal enum class CubeMode(val tag: String, val args: String) {
    CLASSIC("Classic", "--classic"),
    IMGUI("ImGui", ""),
    VULKAN("Vulkan", "--cube vk --vsync"),
    DX11("DX11", "--cube dx11 --vsync"),
    OPENGL("OpenGL", "--cube gl --vsync");

    companion object {
        fun defaultFor(mali: Boolean) = if (mali) CLASSIC else IMGUI
    }
}

// The upstream ImGui footer reserves ten ASCII characters. Keep the hardware model
// where possible. The full system renderer is shown on the Android launch screen.
internal fun cubeGpuLabel(renderer: String): String {
    val model = Regex("""(?i)(?:mali|immortalis)[- ]*(?:immortalis[- ]*)?([gt]\d{2,4})""").find(renderer)
    if (model != null) return "Mali-" + model.groupValues[1].uppercase()
    val adreno = Regex("""(?i)adreno\s*(?:\(tm\))?\s*(\d{3})\b""").find(renderer)
    if (adreno != null) return "Adreno " + adreno.groupValues[1]
    return renderer.trim().takeIf { it.length in 1..10 && it.all { c -> c in ' '..'~' } } ?: "GPU Info"
}
