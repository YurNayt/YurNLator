package com.winlator.cmod.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun GameFolderDllPreference(
    environment: String,
    inherited: String = "",
    shortcut: Shortcut? = null,
    onChanged: (String) -> Unit
) {
    val key = GameFolderDllOverrides.VARIABLE
    val overrides = (envValue(environment, key) ?: envValue(inherited, key)).orEmpty()
    val baseline = rememberSaveable(shortcut?.path) { overrides }
    val detected by produceState<List<String>?>(if (shortcut == null) emptyList() else null, shortcut) {
        value = null
        value = shortcut?.let { game ->
            withContext(Dispatchers.IO) {
                val files = runCatching { GameFiles.executable(game)?.parentFile?.listFiles() }.getOrNull().orEmpty()
                GameFolderDllOverrides.names.filter { dll ->
                    files.any { it.name.equals("$dll.dll", ignoreCase = true) && it.isFile }
                }
            }
        }.orEmpty()
    }
    val found = detected.orEmpty()
    val selectable = found.ifEmpty { GameFolderDllOverrides.names }
    val preferred = selectable.filter { GameFolderDllOverrides.preferred(overrides, it) }

    fun change(dlls: List<String>, enabled: Boolean) {
        val updated = GameFolderDllOverrides.update(overrides, baseline, dlls, enabled)
        if (updated != overrides) onChanged(GameFolderDllOverrides.applyToEnvironment(environment, inherited, updated))
    }

    SettingsCard {
        SettingToggle("Prefer game-folder DLLs", preferred.size == selectable.size, enabled = detected != null) {
            change(selectable, it)
        }
        if (preferred.isNotEmpty() && preferred.size < selectable.size) {
            Text(
                uiStr(R.string.l_ed_prefer_game_dlls_partial),
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        found.forEach { dll ->
            SettingsDivider()
            SettingToggle("$dll.dll", dll in preferred) { change(listOf(dll), it) }
        }
    }
}
