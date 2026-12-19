package com.winlator.cmod.ui.settings

import com.winlator.cmod.core.Adreno850
import com.winlator.cmod.ui.theme.windowWallpaper
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.DriverNames
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.contents.PanVkTargets
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.core.LocalInstalls
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.ui.components.ALL_COMPONENT_TYPES
import com.winlator.cmod.ui.components.BrowserItem
import com.winlator.cmod.ui.components.ComponentBrowser
import com.winlator.cmod.ui.components.GPU_DRIVER
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen GPU driver downloads from the container / shortcut editor: the same
 * browser as Settings > Components, opened on "GPU driver" with the author selector.
 * A finished download is installed and selected through [onInstall] (the caller
 * reloads its list), so the dialog can stay open for more.
 */
@Composable
internal fun DriverDownloadsDialog(
    options: List<DriverOption>,
    installing: Set<String>,
    onInstall: (DriverOption) -> Unit,
    onDismiss: () -> Unit,
    selected: String = "",
    onSelected: (String) -> Unit = {}
) {
    var removing by remember { mutableStateOf<BrowserItem?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gpuType = remember { ALL_COMPONENT_TYPES.filter { it.key == GPU_DRIVER } }

    // Installed drivers by id; downloads by their URL (unique across authors).
    val items = remember(options) {
        options.map { o ->
            BrowserItem(
                id = o.remoteUrl ?: o.id,
                type = GPU_DRIVER,
                name = o.label,
                author = o.author,
                installed = o.installed,
                removable = o.installed && o.id != "System" && o.id != com.winlator.cmod.contents.AutoMaliDriver.ID &&
                    o.id != PanVkTargets.FAUX_ID && o.id != Adreno850.DRIVER,
                localKey = if (o.installed) LocalInstalls.key(GPU_DRIVER, o.id) else null,
                driverSourceId = o.sourceId
            )
        }
    }
    val busyIds = remember(installing) {
        installing.filter { it.startsWith("driver:") }.map { it.removePrefix("driver:") }.toSet()
    }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { AdrenotoolsManager(context).installDriver(uri) }.getOrDefault("")
            }
            if (id.isBlank()) Toast.makeText(context, uiStr(R.string.l_rt_not_a_driver_archive_zip_with), Toast.LENGTH_LONG).show()
            else {
                LocalInstalls.mark(context, GPU_DRIVER, id)
                onInstall(DriverOption(id, id, true))
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = windowFill(MaterialTheme.colorScheme.background)) {
            KeepDialogFullscreen()
            ComponentBrowser(
                modifier = Modifier.windowWallpaper(),
                items = items,
                loading = false,
                types = gpuType,
                initialType = GPU_DRIVER,
                onClose = onDismiss,
                onInstall = { item -> options.firstOrNull { (it.remoteUrl ?: it.id) == item.id }?.let(onInstall) },
                onRemove = { removing = it },
                onLocalPackage = {
                    fileLauncher.launch(arrayOf("*/*"))
                },
                busyIds = busyIds,
                busyLabel = uiStr(R.string.l_ob_downloading),
                downloadKey = { "driver:" + it.id }
            )
        }
    }

    removing?.let { item ->
        AppearanceAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(uiStr(R.string.l_pre_delete_1_s, DriverNames.parse(item.name).title)) },
            text = { Text(uiStr(R.string.l_dd_the_driver_files_are_removed_containers)) },
            confirmButton = {
                TextButton(onClick = {
                    val id = item.id
                    removing = null
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { AdrenotoolsManager(context).removeDriver(id) } }
                        LocalInstalls.forget(context, LocalInstalls.key(GPU_DRIVER, id))
                        if (id.equals(selected, ignoreCase = true)) onSelected(GpuProfileManager.defaultGraphicsDriverVersion(context))
                        DriverSources.revision.intValue++ // editors reload their driver list
                    }
                }) { Text(uiStr(R.string.l_set_delete)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(uiStr(R.string.l_qm_cancel)) } }
        )
    }
}
