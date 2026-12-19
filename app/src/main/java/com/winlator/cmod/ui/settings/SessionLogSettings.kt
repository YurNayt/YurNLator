package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.winlator.cmod.session.LogCatalog
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.R
import com.winlator.cmod.SettingsFragment
import com.winlator.cmod.session.SessionLogs
import com.winlator.cmod.ui.uiStr

@Composable
internal fun SessionLogSettings(
    mode: String,
    custom: SessionLogs,
    customLabel: String,
    onModeChanged: (String) -> Unit,
    onCustomChanged: (SessionLogs) -> Unit,
) {
    val context = LocalContext.current
    SettingsCard {
        SettingMappedChoice(uiStr(R.string.logs), mode, linkedMapOf(
            SessionLogs.OFF to uiStr(R.string.l_qm_off),
            SessionLogs.GLOBAL to uiStr(R.string.l_log_global),
            SessionLogs.CUSTOM to customLabel,
        ), stacked = true, onSelectedId = onModeChanged)
        ExpandSettings(mode == SessionLogs.CUSTOM) {
            SettingsDivider()
            SettingToggle(uiStr(R.string.enable_wine_debug), custom.wine) {
                onCustomChanged(custom.copy(wine = it))
            }
            ExpandSettings(custom.wine) {
                SettingsDivider()
                WineDebugChannelsRow(custom.channels, remember(context) { SettingsFragment.wineDebugOptions(context) }) {
                    onCustomChanged(custom.copy(channels = it.ifBlank { SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS }))
                }
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.enable_box64_logs), custom.box64) {
                onCustomChanged(custom.copy(box64 = it))
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.l_log_system), custom.system) {
                onCustomChanged(custom.copy(system = it))
            }
            ComponentLogSettings(custom.components, custom.box64, custom.system) {
                onCustomChanged(custom.copy(components = it))
            }
        }
    }
}

@Composable
internal fun ComponentLogSettings(encoded: String, box64: Boolean, system: Boolean, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val groups = remember(context) { LogCatalog.get(context).components.groupBy { it.group } }
    val russian = LocalConfiguration.current.locales[0].language == "ru"
    val selected = remember(encoded) {
        SessionLogs.componentValues(encoded)
    }
    var expanded by remember { mutableStateOf("") }
    groups.forEach { (group, entries) ->
        if (group == "Logcat" && !system) return@forEach
        if (group == "Box64" && !box64) return@forEach
        val active = entries.count { it.key in selected }
        val open = expanded == group
        Row(Modifier.fillMaxWidth().clickable { expanded = if (open) "" else group }
            .padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(group, Modifier.weight(1f))
            Text("$active / ${entries.size}  " + if (open) "▴" else "▾")
        }
        if (open) {
            entries.forEach { entry ->
                val options = linkedMapOf("" to if (russian) "По умолчанию" else "Default")
                for (value in entry.values) {
                    options[value] = when {
                        entry.key == "FEX_SILENTLOG" -> if (russian) "Включено" else "On"
                        entry.values == listOf("0", "1") && value == "0" -> uiStr(R.string.l_qm_off)
                        entry.values == listOf("0", "1") || entry.values == listOf("1") ->
                            if (russian) "Включено" else "On"
                        else -> value
                    }
                }
                val heavy = entry.key.contains("TRACE") || entry.key.contains("DUMP")
                val title = entry.label(russian) + when {
                    !heavy -> ""
                    russian -> " · большой лог"
                    else -> " · large log"
                }
                SettingMappedChoice(title, selected[entry.key].orEmpty(), options,
                    inline = false, stacked = true) { value ->
                    val updated = selected.toMutableMap()
                    if (value.isEmpty()) updated.remove(entry.key) else updated[entry.key] = value
                    onChange(updated.entries.joinToString(",") { "${it.key}:${it.value}" })
                }
            }
        }
        SettingsDivider()
    }
}
