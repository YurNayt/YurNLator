package com.winlator.cmod.ui.settings

import android.content.SharedPreferences
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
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
            SystemAndComponentLogs(custom, onCustomChanged)
        }
    }
}

internal fun SessionLogs.saveSystemAndComponents(editor: SharedPreferences.Editor) {
    editor.putBoolean(SessionLogs.SYSTEM_PREF, system)
        .putBoolean(SessionLogs.COMPONENTS_ENABLED, componentsEnabled)
        .putString(SessionLogs.COMPONENTS, components)
}

// The legacy settings screen commits its draft only when Confirm is pressed.
class LegacyLogSettings(view: ComposeView, prefs: SharedPreferences) {
    private var draft by mutableStateOf(SessionLogs.global(prefs))

    init {
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            WinZOverlayTheme {
                Column { SystemAndComponentLogs(draft) { draft = it } }
            }
        }
    }

    fun save(editor: SharedPreferences.Editor) = draft.saveSystemAndComponents(editor)
}

@Composable
internal fun SystemAndComponentLogs(logs: SessionLogs, onChange: (SessionLogs) -> Unit) {
    val context = LocalContext.current
    val catalog = remember(context) { LogCatalog.get(context) }
    val groups = remember(catalog) { catalog.components.filter { it.group != "Logcat" }.groupBy { it.group } }
    val russian = LocalConfiguration.current.locales[0].language == "ru"
    val selected = remember(logs.components) { SessionLogs.componentValues(logs.components) }
    var category by rememberSaveable { mutableStateOf(groups.keys.first()) }

    @Composable
    fun channel(entry: LogCatalog.Entry) {
        val options = linkedMapOf("" to if (russian) "По умолчанию" else "Default")
        for (value in entry.values) {
            options[value] = when {
                entry.key == "LOGCAT_LEVEL" -> when (value) {
                    "V" -> if (russian) "V · Все сообщения" else "V · Verbose"
                    "D" -> if (russian) "D · Отладка" else "D · Debug"
                    "I" -> if (russian) "I · Информация" else "I · Info"
                    "W" -> if (russian) "W · Предупреждения" else "W · Warning"
                    "E" -> if (russian) "E · Ошибки" else "E · Error"
                    "F" -> if (russian) "F · Критические ошибки" else "F · Fatal"
                    else -> value
                }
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
            inline = true, stacked = true) { value ->
            val updated = selected.toMutableMap()
            if (value.isEmpty()) updated.remove(entry.key) else updated[entry.key] = value
            onChange(logs.copy(components = SessionLogs.encode(updated)))
        }
    }

    SettingToggle(uiStr(R.string.l_log_system), logs.system) {
        onChange(logs.copy(system = it))
    }
    ExpandSettings(logs.system) {
        SettingsDivider()
        channel(catalog.components.first { it.key == "LOGCAT_LEVEL" })
    }
    SettingsDivider()
    SettingToggle(uiStr(R.string.l_log_components), logs.componentsEnabled) {
        onChange(logs.copy(componentsEnabled = it))
    }
    ExpandSettings(logs.componentsEnabled) {
        LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(groups.keys.toList(), key = { it }) { group ->
                EditorCategoryTile(group, category == group) { category = group }
            }
        }
        groups.getValue(category).forEach { entry ->
            key(entry.key) {
                SettingsDivider()
                channel(entry)
            }
        }
    }
}
