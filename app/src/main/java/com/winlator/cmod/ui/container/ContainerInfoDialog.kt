package com.winlator.cmod.ui.container

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.contents.AutoMaliDriver
import com.winlator.cmod.contents.PanVkTargets
import com.winlator.cmod.core.Adreno850
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.ui.settings.PresetKind
import com.winlator.cmod.ui.settings.containerPresetName
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.directorySize
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class RuntimeInfo(val arch: String, val translator: String, val preset: String = "")

private fun runtimeInfo(context: Context, container: Container): RuntimeInfo {
    val contents = ContentsManager(context).apply { syncContents() }
    val wine = WineInfo.fromIdentifier(context, contents, container.wineVersion)
    val emulator = Cross86Runtime.launchEmulator(container.emulator ?: "FEXCore", container.wineVersion, wine)
    val revision = Cross86Runtime.revision(emulator)
    val fex = container.getFEXCoreVersion().orEmpty().ifBlank { DefaultVersion.FEXCORE }
    val box = container.box64Version.orEmpty()
    val cpu = translatorVersions(wine.isArm64EC, emulator, revision, fex,
        box.ifBlank { if (wine.isArm64EC) DefaultVersion.WOWBOX64 else DefaultVersion.BOX64 })
    fun fexPreset() = containerPresetName(context, PresetKind.FEXCORE, container.getFEXCorePreset())
    fun boxPreset() = containerPresetName(context, PresetKind.BOX64, container.box64Preset)
    val preset = when {
        !wine.isArm64EC -> boxPreset()
        revision != null -> containerPresetName(context, PresetKind.CROSS86, container.cross86Preset)
        emulator.equals("FEXCore", true) -> fexPreset()
        else -> "FEXCore · ${fexPreset()}\nWOWBox64 · ${boxPreset()}"
    }
    return RuntimeInfo(wine.arch, cpu, preset)
}

private data class InfoTile(val icon: ImageVector, val title: String, val value: String, val detail: String = "")

@Composable
internal fun ContainerInfoDialog(
    container: Container,
    onDismiss: () -> Unit,
    extraDetails: @Composable () -> Unit = {},
    onOpenFolder: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    actions: @Composable (Modifier, Modifier) -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val runtime by produceState(RuntimeInfo("…", "…"), container) {
        value = withContext(Dispatchers.IO) {
            runCatching { runtimeInfo(context, container) }.getOrDefault(RuntimeInfo("—", "—"))
        }
    }
    val path = container.rootDir.absolutePath
    val copyPath: () -> Unit = {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(container.name, path))
    }
    val wrapper = container.getDXWrapper().orEmpty()
    val disabled = uiStr(R.string.l_qm_none)
    val directX = remember(container, disabled) {
        val config = container.getDXWrapperConfig()
        val dxvk = readConfig(config, "version", ',').ifBlank { DefaultVersion.DXVK }
        val vkd3d = readConfig(config, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D }
        wrapperVersions(wrapper, dxvk, vkd3d, disabled)
    }
    val driverId = readConfig(container.graphicsDriverConfig, "version", ';')
    val driver by produceState(driverId, driverId, context) {
        val selected = driverId.ifBlank { withContext(Dispatchers.IO) { GpuProfileManager.defaultGraphicsDriverVersion(context) } }
        value = when (selected) {
            AutoMaliDriver.ID -> "Mesa ${AutoMaliDriver.VERSION}-devel"
            Adreno850.DRIVER -> Adreno850.LABEL
            PanVkTargets.FAUX_ID -> "PanVK Faux123 universal v2.0.0"
            else -> selected
        }
    }
    val screen = landscapeDisplaySize()
    val pixels = normalizeResolution(container.screenSize.orEmpty())
    val aspect = resolutionAspect(pixels, screen.width, screen.height)
    val preset = runtime.preset.takeIf { it.isNotBlank() }?.let { uiStr(R.string.l_pre_preset) + " · " + it }.orEmpty()
    val tiles = listOf(
        InfoTile(Icons.Outlined.DesktopWindows, uiStr(R.string.l_bench_resolution), pixels, aspect),
        InfoTile(Icons.Outlined.Dns, uiStr(R.string.graphics_driver), driver),
        InfoTile(Icons.Outlined.Layers, uiStr(R.string.dxwrapper), directX),
        InfoTile(Icons.Outlined.Memory, uiStr(R.string.l_cpu_translator), runtime.translator, preset)
    )
    ContainerActionDialog(onDismiss, container.name, showCloseIcon = false, details = { largeRail ->
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InfoLabel(uiStr(R.string.yurn_wine_proton))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = MaterialTheme.shapes.medium, color = colors.primaryContainer) {
                        Icon(Icons.Outlined.Layers, null, Modifier.padding(9.dp).size(22.dp), tint = colors.onPrimaryContainer)
                    }
                    Text(wineDisplayName(container.wineVersion.orEmpty()), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 304.dp) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (pair in tiles.chunked(columns)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (tile in pair) {
                            Surface(Modifier.weight(1f).fillMaxHeight(), shape = MaterialTheme.shapes.medium,
                                color = colors.surfaceVariant.copy(alpha = .38f), border = BorderStroke(1.dp, colors.outlineVariant)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        InfoLabel(tile.title, Modifier.weight(1f))
                                        Icon(tile.icon, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                                    }
                                    SelectionContainer {
                                        Text(tile.value.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (tile.detail.isNotBlank()) {
                                        Text(tile.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InfoLabel(uiStr(R.string.l_drv_path))
            Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant.copy(alpha = .38f),
                border = BorderStroke(1.dp, colors.outlineVariant)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = copyPath) { Icon(Icons.Outlined.ContentCopy, uiStr(R.string.ctr_copy_path)) }
                }
            }
            if (!largeRail && onOpenFolder != null) QuickActions(null, onOpenFolder, onExport)
        }
        extraDetails()
    }, summary = { largeRail ->
        if (largeRail && onOpenFolder != null) {
            val showStatus = maxHeight >= 205.dp
            val showHeading = maxHeight >= 92.dp
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (showHeading) {
                    HorizontalDivider(color = colors.outlineVariant)
                    InfoLabel(uiStr(R.string.ctr_quick_actions))
                }
                QuickActions(copyPath, onOpenFolder, onExport)
                if (showStatus) {
                    val size by produceState("…", container) {
                        value = withContext(Dispatchers.IO) {
                            try {
                                StringUtils.formatBytes(directorySize(container.rootDir))
                            } catch (_: SecurityException) {
                                "—"
                            }
                        }
                    }
                    InfoLabel(uiStr(R.string.ctr_status))
                    for ((key, value) in listOf("ABI" to runtime.arch, uiStr(R.string.graphics_driver) to driver,
                        uiStr(R.string.l_gd_size) to size)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(key, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(value, Modifier.weight(1.3f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }) { first, second, third ->
        ContainerInfoAction(uiStr(R.string.l_qm_close), first, ContainerActionStyle.PRIMARY, onClick = onDismiss)
        actions(second, third)
    }
}

@Composable
private fun InfoLabel(label: String, modifier: Modifier = Modifier) {
    Text(label, modifier, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun QuickActions(copy: (() -> Unit)?, folder: (() -> Unit)?, export: (() -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (copy != null) IconButton(onClick = copy) { Icon(Icons.Outlined.ContentCopy, uiStr(R.string.ctr_copy_path)) }
        if (folder != null) IconButton(onClick = folder) { Icon(Icons.Outlined.FolderOpen, uiStr(R.string.ctr_open_folder)) }
        if (export != null) IconButton(onClick = export) { Icon(Icons.Outlined.FileUpload, uiStr(R.string.ctr_export_config)) }
    }
}
