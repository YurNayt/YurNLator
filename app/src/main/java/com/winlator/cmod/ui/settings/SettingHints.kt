package com.winlator.cmod.ui.settings

import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import com.winlator.cmod.R
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.uiStr

/**
 * A short line under a setting: which GPU / CPU it is for (settings that only work on some
 * hardware), and the English name of settings whose translation is less known than the term.
 */
internal object SettingHints {
    private val hardware: Map<String, Int> = mapOf(
        "Rendering Mode" to R.string.l_hint_turnip,
        "Force SSBS (CPU speed fix, arm64ec)" to R.string.l_hint_ssbs,
        "Display backend" to R.string.l_hint_wayland,
        "Color order" to R.string.l_hint_color_order,
        "Graphics Driver" to R.string.l_hint_freedreno,
        "Driver Version" to R.string.l_hint_vk_driver,
        "Gamepad API" to R.string.l_hint_pad_api,
        "Game language" to R.string.l_hint_game_lang,
        "Upscaler Backend" to R.string.l_upscale_hint_backend,
        "FSR 4 Model Version" to R.string.l_upscale_hint_model,
        "FSR 4 Execution Target" to R.string.l_upscale_hint_target,
        "NPU Sync Mode" to R.string.l_upscale_hint_sync,
        "Hexagon NPU Power Profile" to R.string.l_upscale_hint_power,
        "RCAS Sharpness" to R.string.l_upscale_hint_sharpness,
        "Game Hook / GPU Spoof" to R.string.l_upscale_hint_hook,
        "NVIDIA RTX 2060 / DLSS Spoofing" to R.string.l_upscale_hint_rtx,
        "Run programs as administrator" to R.string.l_hint_run_admin,
        "Prefer game-folder DLLs" to R.string.l_hint_prefer_game_dlls,
    )

    /** Shown with their English name when the app is in another language. */
    private val englishName = setOf("Exclusive Input")

    fun of(label: String): String? {
        val parts = ArrayList<String>(2)
        if (label in englishName && L10nDict.t(label) != label) parts += label
        hardware[label]?.let { parts += uiStr(it) }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }
}

@Composable
internal fun SettingHint(hint: String?) {
    if (hint == null) return
    Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
