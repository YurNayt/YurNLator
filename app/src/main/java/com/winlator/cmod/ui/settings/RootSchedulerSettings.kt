package com.winlator.cmod.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.RootThermalManager
import com.winlator.cmod.perf.PerfGpuTurbo
import com.winlator.cmod.perf.RootManager
import com.winlator.cmod.ui.components.SelectionFilterChip
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
                RootTemperatureSlider(
                    uiStr(R.string.l_neuralscale_cpu_target),
                    draft.cpuTarget,
                    RootThermalManager.CPU_TARGET_SLIDER_MIN_C..RootThermalManager.CPU_TARGET_SLIDER_MAX_C,
                    RootThermalManager.effectiveManualCpuTarget(draft.cpuTarget)
                ) { draft = draft.copy(cpuTarget = it) }
            }
            SettingsCard(border = border) {
                RootTemperatureSlider(
                    uiStr(R.string.l_neuralscale_battery_target),
                    draft.batteryTarget,
                    RootThermalManager.BATT_TARGET_SLIDER_MIN_C..RootThermalManager.BATT_TARGET_SLIDER_MAX_C,
                    RootThermalManager.effectiveManualBattTarget(draft.batteryTarget)
                ) { draft = draft.copy(batteryTarget = it) }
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
private fun RootTemperatureSlider(
    label: String,
    requested: Int,
    range: IntRange,
    effective: Int,
    onSelect: (Int) -> Unit
) {
    val auto = uiStr(R.string.l_neuralscale_auto_target)
    val requestedLabel = if (effective == 0) auto else "$requested °C"
    val stateLabel = if (effective != 0 && effective != requested) {
        uiStr(R.string.l_neuralscale_applied_target, effective)
    } else requestedLabel
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (effective != 0) Text(requestedLabel, style = MaterialTheme.typography.labelLarge)
            SelectionFilterChip(effective == 0, onClick = { onSelect(0) }, label = { Text(auto) })
        }
        Slider(
            value = (if (effective == 0) range.first else requested.coerceIn(range)).toFloat(),
            onValueChange = { onSelect(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = 0,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = stateLabel
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${range.first} °C", style = MaterialTheme.typography.labelSmall)
            Text("${range.last} °C", style = MaterialTheme.typography.labelSmall)
        }
        if (effective != 0 && effective != requested) {
            Text(
                stateLabel,
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
