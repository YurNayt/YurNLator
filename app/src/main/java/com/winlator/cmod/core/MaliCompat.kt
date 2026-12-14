package com.winlator.cmod.core

import android.content.Context
import java.util.Locale

/**
 * Which component versions make sense under the Mali GPU profile.
 *
 * Mali runs games through the system Vulkan driver (plus a wrapper), so:
 *  - GPU drivers (adrenotools: Turnip, Qualcomm builds) load only on Adreno -> hidden;
 *    PanVK builds (open Mesa driver for Mali) stay.
 *  - DXVK: all non-Adreno-only builds are available; newer versions may need Vulkan 1.3 and a
 *    compatible wrapper, so users can try versions beyond the older Mali-tested range.
 *  - VKD3D-Proton up to 2.14 (Winlator Mali ships 2.8 and 2.14.1); 2.8 max on Vulkan < 1.3.
 *  - Wine / Proton, Box64, FEX are CPU-side and fit any GPU; only builds marked for
 *    Adreno / Turnip are hidden.
 * Builds named for Mali always fit.
 */
object MaliCompat {
    @Volatile private var vulkan13: Boolean? = null

    /** Compatibility filtering applies under the Mali profile. */
    @JvmStatic
    fun active(context: Context): Boolean = GpuProfileManager.current(context) == GpuProfile.MALI

    /** System Vulkan driver reports 1.3+. Unknown -> assume yes (don't hide too much). */
    @JvmStatic
    fun hasVulkan13(context: Context): Boolean {
        vulkan13?.let { return it }
        val v = runCatching { GPUInformation.getVulkanVersion(null, context) }.getOrNull().orEmpty()
        val parts = v.split('.').mapNotNull { it.trim().toIntOrNull() }
        val ok = if (parts.size >= 2) parts[0] > 1 || (parts[0] == 1 && parts[1] >= 3) else true
        return ok.also { vulkan13 = it }
    }

    private val adrenoOnly = Regex("turnip|adreno|qualcomm|freedreno|\\bqcom\\b|snapdragon|\\ba[67]\\d\\d\\b|8gen|8 ?elite")

    /**
     * Whether a component fits a Mali GPU. [type] is the content type ("DXVK", "dxvk",
     * "VKD3D", "AdrenoTools", "Wine", "Proton"…), [name] its version name.
     */
    @JvmStatic
    fun fits(context: Context, type: String, name: String): Boolean {
        val t = type.lowercase(Locale.ENGLISH)
        val n = name.lowercase(Locale.ENGLISH)
        if ("mali" in n) return true
        return when (t) {
            // Turnip / Qualcomm drivers load only on Adreno; PanVK (Mesa for Mali) is the exception.
            "adrenotools" -> n == "system" || n == "auto-mali" || Regex("panvk|panfrost|kbase|fourfect|faux123").containsMatchIn(n)
            "dxvk" -> {
                if (Regex("\\ba6xx\\b").containsMatchIn(n)) return false
                if ("d8vk" in n || "sarek" in n) return true
                if (adrenoOnly.containsMatchIn(n)) return false
                true
            }
            "vkd3d" -> {
                if (adrenoOnly.containsMatchIn(n)) return false
                val v = lead(t, name) ?: return true
                val maxMinor = if (hasVulkan13(context)) 14 else 8
                v[0] < 2 || (v[0] == 2L && v.getOrElse(1) { 0L } <= maxMinor)
            }
            "wrapper" -> true
            else -> !adrenoOnly.containsMatchIn(n)
        }
    }

    private fun lead(type: String, name: String): List<Long>? =
        VersionGroups.parse(type, name).lead.takeIf { it.isNotEmpty() }

    /**
     * Benchmark-named builds (antutu…) with a Winlator Mali wrapper: the current BCn layer asks
     * for ASTC HDR, the wrapper then fails to create the device (winevulkan assert); the legacy
     * layer doesn't. Used at launch and shown in the editors.
     */
    @JvmStatic
    fun forcesLegacyBcn(context: Context, wrapperId: String?): Boolean =
        context.packageName != "com.yurnayt.yurnlator" && wrapperId != null &&
            wrapperId.startsWith("mali-wrapper") &&
            !wrapperId.startsWith("mali-wrapper-gamenative")
}
