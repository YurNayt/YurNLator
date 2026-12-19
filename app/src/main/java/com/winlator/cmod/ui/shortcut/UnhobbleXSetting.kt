package com.winlator.cmod.ui.shortcut

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.UnhobbleX
import com.winlator.cmod.core.unpack.SevenZip
import com.winlator.cmod.ui.settings.EditorConfigurationRow
import com.winlator.cmod.ui.settings.EditorConfigurationSheet
import com.winlator.cmod.ui.settings.SettingMappedChoice
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

private fun update(context: Context, exe: File, threads: Int?) {
    val temp = Files.createTempDirectory(context.cacheDir.toPath(), "physx-").toFile()
    try {
        UnhobbleX.apply(exe, threads, {
            context.assets.open("unhobblex/PhysXLoader.dll").use { it.readBytes() }
        }) { msi ->
            // Extract only the required MSI streams, without executing the installer.
            val proc = SevenZip.newProcess(context, "e", "-y", "-bd", "-bso0", "-bsp0",
                "-o${temp.absolutePath}", "-ssc-", msi.absolutePath, "PhysXCore.dll.*",
                "PhysXCooking.dll.*", "NxCooking.dll.*", "*cudart*.dll.*")
                .redirectErrorStream(true).redirectOutput(File("/dev/null")).start()
            try {
                check(proc.waitFor(120, TimeUnit.SECONDS) && proc.exitValue() == 0)
            } finally { if (proc.isAlive) proc.destroyForcibly() }
            UnhobbleX.runtimeFiles(temp)
        }
    } finally { temp.deleteRecursively() }
}

@Composable
internal fun UnhobbleXSetting(shortcut: Shortcut) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var target by remember(shortcut) { mutableStateOf<File?>(null) }
    var status by remember(shortcut) { mutableStateOf(UnhobbleX.Status()) }
    var error by remember(shortcut) { mutableIntStateOf(0) }
    LaunchedEffect(shortcut) {
        val resolved = withContext(Dispatchers.IO) { runCatching { UnhobbleX.target(ShortcutExe.current(shortcut)) }.getOrNull() }
        resolved?.let { exe ->
            withContext(Dispatchers.IO) { runCatching { UnhobbleX.status(exe) } }
                .onSuccess { status = it }.onFailure { error = R.string.ux_conflict }
            target = exe
        }
    }
    val exe = target ?: return
    var open by remember(exe) { mutableStateOf(false) }
    var busy by remember(exe) { mutableStateOf(false) }
    val title = uiStr(R.string.ux_title)
    val options = listOf(0, 2, 4, 6, 8).associate { it.toString() to if (it == 0) uiStr(R.string.l_qm_auto) else it.toString() }
    val summary = when {
        status.recovery -> uiStr(R.string.ux_restore)
        error != 0 -> uiStr(error)
        status.threads == null -> uiStr(R.string.l_qm_off)
        else -> uiStr(R.string.ux_count, options[status.threads.toString()].orEmpty())
    }
    EditorConfigurationRow(title, summary) { open = true }
    if (!open) return
    var enabled by remember(exe) { mutableStateOf(status.threads != null) }
    var threads by remember(exe) { mutableIntStateOf(status.threads ?: 0) }
    EditorConfigurationSheet(title, onDismiss = { if (!busy) open = false }, onApply = {
        if (!busy) {
            val selection = if (enabled) threads else null
            if (selection == status.threads && !status.recovery) open = false
            else {
                busy = true
                error = 0
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { update(context, exe, selection) } to runCatching { UnhobbleX.status(exe) }
                    }
                    result.second.onSuccess {
                        status = it
                        if (it.recovery) enabled = false
                    }
                    val failure = result.first.exceptionOrNull() ?: result.second.exceptionOrNull()
                    if (failure == null) open = false
                    else error = when ((failure as? UnhobbleX.Failure)?.problem) {
                        UnhobbleX.Problem.CORE -> R.string.ux_core
                        UnhobbleX.Problem.MSI_MISSING -> R.string.ux_msi
                        UnhobbleX.Problem.CONFLICT -> R.string.ux_conflict
                        else -> R.string.ux_io
                    }
                    busy = false
                }
            }
        }
    }) { border ->
        SettingsCard(border = border) {
            SettingToggle(uiStr(R.string.ux_enable), enabled, enabled = !busy && !status.recovery) { enabled = it }
            if (enabled && !busy) {
                SettingMappedChoice(uiStr(R.string.ux_threads), threads.toString(), options,
                    inline = true, inlineOptionBorder = border) { threads = it.toInt() }
            }
            Text(uiStr(R.string.ux_note), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
            if (exe.name.equals("mafia2.exe", true))
                Text(uiStr(R.string.ux_mafia), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
            val message = when {
                busy -> R.string.ux_busy
                error != 0 -> error
                status.recovery -> R.string.ux_restore
                status.worked -> R.string.ux_worked
                status.threads != null -> R.string.ux_pending
                else -> 0
            }
            if (message != 0) Text(uiStr(message), Modifier.padding(14.dp),
                color = if (error != 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}
