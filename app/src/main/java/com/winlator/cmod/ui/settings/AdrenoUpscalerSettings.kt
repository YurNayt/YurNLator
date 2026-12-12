package com.winlator.cmod.ui.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.winlator.cmod.R
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.ui.uiStr

internal data class AdrenoUpscalerConfig(
    val mode: String,
    val backend: String,
    val power: String,
    val npuSync: String,
    val sharpness: Int
)

@Composable
internal fun AdrenoUpscalerSetting(
    context: Context,
    config: AdrenoUpscalerConfig,
    onApply: (AdrenoUpscalerConfig) -> Unit
) {
    if (!remember(context) { GPUInformation.isAdrenoGPU(context) }) return
    var open by remember { mutableStateOf(false) }
    val title = uiStr(R.string.l_upscale_title)
    EditorConfigurationRow(title, upscalerChoiceLabel(config.mode, config.backend)) { open = true }
    if (!open) return

    var draft by remember { mutableStateOf(config) }
    EditorConfigurationSheet(title, onDismiss = { open = false }, onApply = {
        if (draft != config) onApply(draft)
        open = false
    }) { border ->
        Fsr4NpuSettingsCards(
            mode = draft.mode,
            power = draft.power,
            engine = draft.backend,
            npuSync = draft.npuSync,
            sharpnessPct = draft.sharpness,
            border = border,
            onModeChanged = { draft = draft.copy(mode = it) },
            onPowerChanged = { draft = draft.copy(power = it) },
            onEngineChanged = { draft = draft.copy(backend = it) },
            onNpuSyncChanged = { draft = draft.copy(npuSync = it) },
            onSharpnessChanged = { draft = draft.copy(sharpness = it) }
        )
    }
}
