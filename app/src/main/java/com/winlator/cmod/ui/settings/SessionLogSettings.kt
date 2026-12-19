package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    stacked: Boolean = false,
    onModeChanged: (String) -> Unit,
    onCustomChanged: (SessionLogs) -> Unit,
) {
    val context = LocalContext.current
    SettingsCard {
        SettingMappedChoice(uiStr(R.string.logs), mode, linkedMapOf(
            SessionLogs.OFF to uiStr(R.string.l_qm_off),
            SessionLogs.GLOBAL to uiStr(R.string.l_log_global),
            SessionLogs.CUSTOM to customLabel,
        ), stacked = stacked, onSelectedId = onModeChanged)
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
        }
    }
}
