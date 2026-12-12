package com.winlator.cmod.ui.settings

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.RootThermalManager
import com.winlator.cmod.perf.PerfGpuTurbo
import com.winlator.cmod.perf.RootManager
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.launch

internal data class RootSchedulerConfig(
    val mode: String,
    val antiSticky: Boolean,
    val waltPrime: Boolean,
    val bypassCharging: Boolean,
    val cpuTarget: Int,
    val batteryTarget: Int
) {
    fun extras(): Map<String, String> = mapOf(
        RootThermalManager.EXTRA_MODE to mode,
        RootThermalManager.EXTRA_ANTI_STICKY to (if (antiSticky) "1" else "0"),
        RootThermalManager.EXTRA_WALT_PRIME to (if (waltPrime) "1" else "0"),
        RootThermalManager.EXTRA_BYPASS_CHG to (if (bypassCharging) "1" else "0"),
        RootThermalManager.EXTRA_CPU_TARGET to cpuTarget.toString(),
        RootThermalManager.EXTRA_BATT_TARGET to batteryTarget.toString()
    )

    companion object {
        fun from(config: RootThermalManager.Config, mode: String = config.mode) = RootSchedulerConfig(
            mode, config.antiSticky, config.waltPrime, config.bypassCharging,
            config.manualCpuTargetC, config.manualBattTargetC
        )
    }
}

private val rootSchedulerModes = linkedMapOf(
    RootThermalManager.MODE_OFF to R.string.l_qm_off,
    RootThermalManager.MODE_BALANCED to R.string.l_qm_balanced,
    RootThermalManager.MODE_MAX to R.string.l_qm_performance,
    RootThermalManager.MODE_COOL to R.string.l_neuralscale_cool
)

@Composable
internal fun RootSchedulerSetting(
    context: Context,
    config: RootSchedulerConfig,
    allowInherit: Boolean = false,
    onApply: (RootSchedulerConfig) -> Unit
) {
    if (!remember(context) { PerfGpuTurbo.isSupported && GPUInformation.isAdrenoGPU(context) }) return
    var open by remember { mutableStateOf(false) }
    val modes = if (allowInherit) {
        mapOf(RootThermalManager.MODE_INHERIT to R.string.l_lbl_container_default) + rootSchedulerModes
    } else rootSchedulerModes
    val title = uiStr(R.string.l_neuralscale_root)
    EditorConfigurationRow(title, uiStr(modes[config.mode] ?: R.string.l_qm_off)) { open = true }
    if (!open) return

    var draft by remember { mutableStateOf(config) }
    val rootState by RootManager.state.collectAsState()
    var granting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    EditorConfigurationSheet(title, onDismiss = { open = false }, onApply = {
        if (draft != config) onApply(draft)
        open = false
    }) { border ->
        SettingsCard(border = border) {
            SettingMappedChoice(
                label = uiStr(R.string.l_qm_mode),
                selectedId = draft.mode,
                entries = modes.mapValues { uiStr(it.value) },
                inline = true,
                inlineOptionBorder = border
            ) { draft = draft.copy(mode = it) }
            Text(
                uiStr(R.string.l_neuralscale_root_help),
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (draft.mode != RootThermalManager.MODE_OFF && draft.mode != RootThermalManager.MODE_INHERIT) {
            SettingsCard(border = border) {
                SettingToggle(uiStr(R.string.l_neuralscale_unstick), draft.antiSticky) { draft = draft.copy(antiSticky = it) }
            }
            SettingsCard(border = border) {
                SettingToggle(uiStr(R.string.l_neuralscale_walt), draft.waltPrime) { draft = draft.copy(waltPrime = it) }
            }
            SettingsCard(border = border) {
                SettingToggle(uiStr(R.string.l_neuralscale_bypass), draft.bypassCharging) { draft = draft.copy(bypassCharging = it) }
            }
            SettingsCard(border = border) {
                RootTemperatureChoice(uiStr(R.string.l_neuralscale_cpu_target), draft.cpuTarget, 78..98, border) {
                    draft = draft.copy(cpuTarget = it)
                }
            }
            SettingsCard(border = border) {
                RootTemperatureChoice(uiStr(R.string.l_neuralscale_battery_target), draft.batteryTarget, 38..44, border) {
                    draft = draft.copy(batteryTarget = it)
                }
            }
            if (rootState != RootManager.RootState.GRANTED) {
                SettingsCard(border = border) {
                    Text(
                        uiStr(when (rootState) {
                            RootManager.RootState.UNAVAILABLE -> R.string.l_qm_no_root_on_this_device
                            RootManager.RootState.DENIED -> R.string.l_qm_root_was_refused
                            else -> R.string.l_qm_clocks_governor_and_cores_need_root
                        }),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (rootState != RootManager.RootState.UNAVAILABLE) {
                        TextButton(
                            enabled = !granting,
                            onClick = {
                                granting = true
                                scope.launch {
                                    try {
                                        RootManager.requestGrant()
                                    } finally {
                                        granting = false
                                    }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) { Text(uiStr(R.string.l_qm_grant_root)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RootTemperatureChoice(
    label: String,
    value: Int,
    targets: IntRange,
    border: BorderStroke?,
    onSelect: (Int) -> Unit
) {
    val entries = (listOf(0) + targets).associate { target ->
        target.toString() to if (target == 0) uiStr(R.string.l_neuralscale_auto_target) else "$target °C"
    }
    SettingMappedChoice(label, value.toString(), entries, inline = true, inlineOptionBorder = border) { onSelect(it.toInt()) }
}
