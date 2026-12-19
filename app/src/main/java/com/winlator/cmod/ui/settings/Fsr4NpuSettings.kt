package com.winlator.cmod.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.Fsr4NpuManager
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.uiStr
import kotlin.math.roundToInt

private const val PRIMARY_OFF = "off"
private const val PRIMARY_FSR3_GPU = "fsr3_gpu"
private const val PRIMARY_AUTO = "auto"
private const val PRIMARY_SGSR2_GPU = "sgsr2_gpu"
private const val PRIMARY_XESS3_GPU = "xess3_gpu"
private const val PRIMARY_FSR4_0_NPU = "fsr4_0_npu"
private const val PRIMARY_FSR4_1_NPU = "fsr4_1_npu"
private const val PRIMARY_FSR4_1_GPU = "fsr4_1_gpu"

private val primaryBackendEntries = linkedMapOf(
    PRIMARY_OFF to R.string.l_upscale_option_off,
    PRIMARY_AUTO to R.string.l_neuralscale_auto,
    PRIMARY_SGSR2_GPU to R.string.l_neuralscale_sgsr2,
    PRIMARY_FSR3_GPU to R.string.l_upscale_option_fsr3,
    PRIMARY_XESS3_GPU to R.string.l_upscale_option_xess,
    PRIMARY_FSR4_0_NPU to R.string.l_upscale_option_fsr402_npu,
    PRIMARY_FSR4_1_NPU to R.string.l_upscale_option_fsr41_npu,
    PRIMARY_FSR4_1_GPU to R.string.l_upscale_option_fsr41_gpu
)

private const val FSR4_VER_402 = "402"
private const val FSR4_VER_412_LITE = "412_lite"
private const val FSR4_VER_FULL = "full"

private val fsr4VersionEntries = linkedMapOf(
    FSR4_VER_402 to R.string.l_upscale_option_model_402,
    FSR4_VER_412_LITE to R.string.l_upscale_option_model_lite,
    FSR4_VER_FULL to R.string.l_upscale_option_model_full
)

private const val TARGET_NPU = "npu"
private const val TARGET_GPU = "gpu"

private val fsr4TargetEntries = linkedMapOf(
    TARGET_GPU to R.string.l_upscale_option_target_gpu,
    TARGET_NPU to R.string.l_upscale_option_target_npu
)

private val npuSyncEntries = linkedMapOf(
    Fsr4NpuManager.SYNC_SYNC to R.string.l_upscale_option_sync,
    Fsr4NpuManager.SYNC_ASYNC to R.string.l_upscale_option_async
)

private val fsr4HookModeEntries = linkedMapOf(
    Fsr4NpuManager.MODE_DLSS to R.string.l_upscale_option_hook_dlss,
    Fsr4NpuManager.MODE_XESS_FSR to R.string.l_upscale_option_hook_fsr,
    Fsr4NpuManager.MODE_AUTO to R.string.l_upscale_option_hook_auto,
    Fsr4NpuManager.MODE_NATIVE to R.string.l_upscale_option_hook_native,
    Fsr4NpuManager.MODE_ULTRAPERF to R.string.l_upscale_option_hook_ultra
)

private val fsr4PowerEntries = linkedMapOf(
    Fsr4NpuManager.POWER_TURBO to R.string.l_upscale_option_power_turbo,
    Fsr4NpuManager.POWER_BURST to R.string.l_upscale_option_power_burst,
    Fsr4NpuManager.POWER_BALANCED to R.string.l_upscale_option_power_balanced,
    Fsr4NpuManager.POWER_LOW to R.string.l_upscale_option_power_low
)

private fun toPrimaryId(normMode: String, normBackend: String): String {
    if (normMode == Fsr4NpuManager.MODE_OFF) return PRIMARY_OFF
    return when (normBackend) {
        Fsr4NpuManager.BACKEND_AUTO -> PRIMARY_AUTO
        Fsr4NpuManager.BACKEND_SGSR2_GPU -> PRIMARY_SGSR2_GPU
        Fsr4NpuManager.BACKEND_FSR3_GPU -> PRIMARY_FSR3_GPU
        Fsr4NpuManager.BACKEND_XESS3_GPU -> PRIMARY_XESS3_GPU
        Fsr4NpuManager.BACKEND_FSR4_0_NPU -> PRIMARY_FSR4_0_NPU
        Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU,
        Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU -> PRIMARY_FSR4_1_NPU
        Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU,
        Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU -> PRIMARY_FSR4_1_GPU
        else -> PRIMARY_FSR4_1_GPU
    }
}

private fun toFsr4Version(normBackend: String): String = when (normBackend) {
    Fsr4NpuManager.BACKEND_FSR4_0_NPU -> FSR4_VER_402
    Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU,
    Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU -> FSR4_VER_FULL
    else -> FSR4_VER_412_LITE
}

private fun combineFsr4Backend(version: String, target: String): String = when (version) {
    FSR4_VER_402 -> if (target == TARGET_GPU) Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU else Fsr4NpuManager.BACKEND_FSR4_0_NPU
    FSR4_VER_FULL -> if (target == TARGET_NPU) Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU else Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU
    else -> if (target == TARGET_NPU) Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU else Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
}

internal fun upscalerChoiceLabel(mode: String, backend: String): String =
    uiStr(primaryBackendEntries.getValue(toPrimaryId(Fsr4NpuManager.normalizeMode(mode), Fsr4NpuManager.normalizeEngine(backend))))

/** Settings for FSR, XeSS, SGSR and the game hook. */
@Composable
internal fun Fsr4NpuSettingsCards(
    mode: String,
    power: String,
    engine: String = Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU,
    npuSync: String = Fsr4NpuManager.SYNC_ASYNC,
    sharpnessPct: Int = Fsr4NpuManager.DEFAULT_SHARPNESS_PCT,
    border: BorderStroke? = null,
    onModeChanged: (String) -> Unit,
    onPowerChanged: (String) -> Unit,
    onEngineChanged: (String) -> Unit = {},
    onNpuSyncChanged: (String) -> Unit = {},
    onSharpnessChanged: (Int) -> Unit = {},
) {
    val normMode = Fsr4NpuManager.normalizeMode(mode)
    val normPower = Fsr4NpuManager.normalizePower(power)
    val normBackend = Fsr4NpuManager.normalizeEngine(engine)
    val normSync = Fsr4NpuManager.normalizeNpuSync(npuSync)
    val normSharp = Fsr4NpuManager.normalizeSharpnessPct(sharpnessPct)

    val primaryId = toPrimaryId(normMode, normBackend)
    val enabled = normMode != Fsr4NpuManager.MODE_OFF
    val isFsr4 = Fsr4NpuManager.isFsr4Backend(normBackend)
    val isNpu = Fsr4NpuManager.isNpuBackend(normBackend)
    val isXess3 = normBackend == Fsr4NpuManager.BACKEND_XESS3_GPU
    val nvidiaSpoofOn = Fsr4NpuManager.usesNvidiaSpoof(normMode)

    val description = when {
        enabled && normBackend == Fsr4NpuManager.BACKEND_AUTO -> R.string.l_neuralscale_auto_help
        enabled && normBackend == Fsr4NpuManager.BACKEND_SGSR2_GPU -> R.string.l_neuralscale_sgsr2
        isXess3 ->
            R.string.l_upscale_desc_xess
        normBackend == Fsr4NpuManager.BACKEND_FSR3_GPU ->
            R.string.l_upscale_desc_fsr3
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU ->
            R.string.l_upscale_desc_lite_gpu
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU ->
            R.string.l_upscale_desc_full_gpu
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU ->
            R.string.l_upscale_desc_lite_npu
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU ->
            R.string.l_upscale_desc_full_npu
        else ->
            R.string.l_upscale_desc_fsr402
    }

    SettingsCard(border = border) {
        SettingMappedChoice(
            label = uiStr(R.string.l_qm_upscaling),
            selectedId = primaryId,
            entries = primaryBackendEntries.mapValues { uiStr(it.value) },
            inline = true,
            stacked = true,
            inlineOptionBorder = border,
            onSelectedId = { chosen ->
                if (chosen == PRIMARY_OFF) {
                    onModeChanged(Fsr4NpuManager.MODE_OFF)
                } else {
                    if (!enabled) onModeChanged(Fsr4NpuManager.MODE_DLSS)
                    val newBackend = when (chosen) {
                        PRIMARY_AUTO -> Fsr4NpuManager.BACKEND_AUTO
                        PRIMARY_SGSR2_GPU -> Fsr4NpuManager.BACKEND_SGSR2_GPU
                        PRIMARY_FSR3_GPU -> Fsr4NpuManager.BACKEND_FSR3_GPU
                        PRIMARY_XESS3_GPU -> Fsr4NpuManager.BACKEND_XESS3_GPU
                        PRIMARY_FSR4_0_NPU -> Fsr4NpuManager.BACKEND_FSR4_0_NPU
                        PRIMARY_FSR4_1_NPU ->
                            if (normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU)
                                Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU
                            else Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU
                        PRIMARY_FSR4_1_GPU ->
                            if (normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU)
                                Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU
                            else Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
                        else -> Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
                    }
                    onEngineChanged(newBackend)
                }
            }
        )
        if (enabled) {
            Text(
                uiStr(description),
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (!enabled) return
    if (isFsr4) {
        val curVer = toFsr4Version(normBackend)
        val curTarget = if (isNpu) TARGET_NPU else TARGET_GPU
        SettingsCard(border = border) {
            SettingMappedChoice(
                label = "FSR 4 Model Version",
                selectedId = curVer,
                entries = fsr4VersionEntries.filterKeys { isNpu || it != FSR4_VER_402 }
                    .mapValues { uiStr(it.value) },
                stacked = true,
                inlineOptionBorder = border,
                onSelectedId = { v -> onEngineChanged(combineFsr4Backend(v, curTarget)) }
            )
        }
        if (curVer != FSR4_VER_402) {
            SettingsCard(border = border) {
                SettingMappedChoice(
                    label = "FSR 4 Execution Target",
                    selectedId = curTarget,
                    entries = fsr4TargetEntries.mapValues { uiStr(it.value) },
                    stacked = true,
                    inlineOptionBorder = border,
                    onSelectedId = { t -> onEngineChanged(combineFsr4Backend(curVer, t)) }
                )
            }
        }
    }
    if (isNpu) {
        SettingsCard(border = border) {
            SettingMappedChoice(
                label = "NPU Sync Mode",
                selectedId = normSync,
                entries = npuSyncEntries.mapValues { uiStr(it.value) },
                stacked = true,
                inlineOptionBorder = border,
                onSelectedId = { onNpuSyncChanged(Fsr4NpuManager.normalizeNpuSync(it)) }
            )
        }
        SettingsCard(border = border) {
            SettingMappedChoice(
                label = "Hexagon NPU Power Profile",
                selectedId = normPower,
                entries = fsr4PowerEntries.mapValues { uiStr(it.value) },
                stacked = true,
                inlineOptionBorder = border,
                onSelectedId = { onPowerChanged(Fsr4NpuManager.normalizePower(it)) }
            )
        }
    }
    if (!isXess3) {
        SettingsCard(border = border) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        L10nDict.t("RCAS Sharpness"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (normSharp == 0) uiStr(R.string.l_qm_off) else "$normSharp%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                SettingHint(SettingHints.of("RCAS Sharpness"))
                Slider(
                    value = normSharp.toFloat(),
                    onValueChange = { onSharpnessChanged(it.roundToInt().coerceIn(0, 100)) },
                    valueRange = 0f..100f
                )
            }
        }
    }
    SettingsCard(border = border) {
        SettingMappedChoice(
            label = "Game Hook / GPU Spoof",
            selectedId = normMode,
            entries = fsr4HookModeEntries.mapValues { uiStr(it.value) },
            inline = true,
            stacked = true,
            inlineOptionBorder = border,
            onSelectedId = { onModeChanged(Fsr4NpuManager.normalizeMode(it)) }
        )
    }
    SettingsCard(border = border) {
        SettingToggle(
            label = "NVIDIA RTX 2060 / DLSS Spoofing",
            checked = nvidiaSpoofOn,
            onChanged = { enableNvSpoof ->
                onModeChanged(
                    if (enableNvSpoof) Fsr4NpuManager.MODE_DLSS
                    else Fsr4NpuManager.MODE_XESS_FSR
                )
            }
        )
    }
}
