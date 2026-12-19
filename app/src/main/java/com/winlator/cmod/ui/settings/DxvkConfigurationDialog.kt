package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.ActionIconSurface
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.VersionGroups
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind
import com.winlator.cmod.ui.components.ChoiceList
import com.winlator.cmod.ui.components.ChoiceOption
import com.winlator.cmod.ui.components.DownloadProgress
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.SequentialScrollColumn
import com.winlator.cmod.ui.components.rememberScrollViewport
import com.winlator.cmod.ui.uiStr

/** Edits only the keys touched in this dialog, leaving the rest of dxwrapperConfig intact. */
internal class DxvkConfigDraft(
    private val initialConfig: String,
    private val defaultDxvk: String,
    private val defaultVkd3d: String
) {
    private var changes by mutableStateOf<Map<String, String>>(emptyMap())

    operator fun get(key: String) = changes[key] ?: readConfig(initialConfig, key, ',')
    operator fun set(key: String, value: String) { changes = changes + (key to value) }

    val dxvkVersion get() = this["version"].ifBlank { defaultDxvk }
    val vkd3dVersion get() = this["vkd3dVersion"].ifBlank { defaultVkd3d }
    val frameRate get() = changes["framerate"] ?: this["framerate"].ifBlank { "0" }

    fun selectDxvk(version: String, useVersionRules: Boolean) {
        this["version"] = version
        if (useVersionRules) {
            val mode = dxvkAsyncMode(version)
            this["async"] = if (mode == DxvkAsyncMode.NONE) "0" else "1"
            this["asyncCache"] = if (mode == DxvkAsyncMode.GPL_ASYNC) "1" else "0"
        }
    }

    fun selectVkd3d(version: String, dxvkCatalog: VersionCatalog?, useVersionRules: Boolean) {
        this["vkd3dVersion"] = version
        if (useVersionRules && isVkd3dEnabled(version) && !isDxvkCompatibleWithVkd3d(dxvkVersion)) {
            dxvkCatalog?.let { catalog ->
                catalog.all.firstOrNull { isDxvkCompatibleWithVkd3d(it) && it in catalog.installed }
                    ?.let { selectDxvk(it, true) }
            }
        }
    }

    fun applyTo(config: String): String = changes.entries.fold(config) { result, (key, value) ->
        writeConfig(result, key, if (key == "framerate") value.ifBlank { "0" } else value, ',')
    }
}

private enum class DxComponent(val key: String) {
    DXVK("DXVK"),
    VKD3D("VKD3D")
}

private val vkd3dLevels = listOf("12_0", "12_1", "12_2", "11_1", "11_0", "10_1", "10_0", "9_3", "9_2", "9_1")

@Composable
internal fun DxvkConfigurationSetting(
    config: String,
    dxvkVersion: String,
    vkd3dVersion: String,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installRuntime: (String, String, (String) -> Unit) -> Unit,
    onApply: (String) -> Unit,
    useVersionRules: Boolean = true
) {
    var open by remember { mutableStateOf(false) }
    Surface(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("DXVK / VKD3D", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    uiStr(R.string.l_dx_configuration),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.Outlined.KeyboardArrowDown, null)
        }
    }
    if (open) {
        val draft = remember { DxvkConfigDraft(config, dxvkVersion, vkd3dVersion) }
        DxvkConfigurationDialog(
            draft, catalog, installing, installRuntime, useVersionRules,
            onDismiss = { open = false },
            onApply = {
                val updated = draft.applyTo(config)
                if (updated != config) onApply(updated)
                open = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DxvkConfigurationDialog(
    draft: DxvkConfigDraft,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installRuntime: (String, String, (String) -> Unit) -> Unit,
    useVersionRules: Boolean,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    var tab by remember { mutableStateOf(DxComponent.DXVK) }
    var expandedComponents by remember { mutableStateOf(emptySet<DxComponent>()) }
    var completedInstalls by remember { mutableStateOf(emptyMap<DxComponent, Map<String, String>>()) }
    val dxvkScroll = rememberScrollState()
    val vkd3dScroll = rememberScrollState()
    val dxvkVersionsScroll = rememberLazyListState()
    val vkd3dVersionsScroll = rememberLazyListState()
    val dxvkCatalog = catalog?.dxvk?.withCompletedInstalls(completedInstalls[DxComponent.DXVK].orEmpty())
    val vkd3dCatalog = catalog?.vkd3d?.withCompletedInstalls(completedInstalls[DxComponent.VKD3D].orEmpty())
    val currentDxvkCatalog by rememberUpdatedState(dxvkCatalog)

    fun recordInstall(component: DxComponent, requested: String, installed: String) {
        val completed = completedInstalls[component].orEmpty() + (requested to installed)
        completedInstalls = completedInstalls + (component to completed)
    }

    fun selectVersion(component: DxComponent, version: String) {
        when (component) {
            DxComponent.DXVK -> draft.selectDxvk(version, useVersionRules)
            DxComponent.VKD3D -> draft.selectVkd3d(version, currentDxvkCatalog, useVersionRules)
        }
        expandedComponents = expandedComponents - component
    }

    val activeDownloads = installing.filter { it.startsWith("DXVK:") || it.startsWith("VKD3D:") }
    val (importingDxvk, importDxvk) = rememberRuntimeFileImporter(DxComponent.DXVK.key) { version ->
        recordInstall(DxComponent.DXVK, version, version)
        selectVersion(DxComponent.DXVK, version)
    }
    val (importingVkd3d, importVkd3d) = rememberRuntimeFileImporter(DxComponent.VKD3D.key) { version ->
        recordInstall(DxComponent.VKD3D, version, version)
        selectVersion(DxComponent.VKD3D, version)
    }
    val importing = importingDxvk || importingVkd3d
    val installingComponent = importing || activeDownloads.isNotEmpty()
    val context = LocalContext.current
    val showMaliTweaks = useVersionRules && remember(context) { !GPUInformation.isAdrenoGPU(context) }
    val component = tab
    val expanded = component in expandedComponents
    val selected = if (component == DxComponent.DXVK) draft.dxvkVersion else draft.vkd3dVersion
    val versions = if (component == DxComponent.DXVK) {
        dxvkCatalog?.let { if (useVersionRules) filterDxvkForVkd3d(it, draft.vkd3dVersion) else it }
    } else vkd3dCatalog

    val landscape = rememberEditorLandscape()
    val viewport = rememberScrollViewport(if (tab == DxComponent.DXVK) dxvkScroll else vkd3dScroll)
    val scheme = MaterialTheme.colorScheme
    val tabColors = SegmentedButtonDefaults.colors()
    val cardBorder = if (scheme.surface.luminance() < scheme.onSurface.luminance()) {
        SegmentedButtonDefaults.borderStroke(tabColors.activeBorderColor)
    } else null
    MotionSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !importing,
        fillWindowWidth = true,
        showCloseButtonInSideSheet = false,
        swipeDismissAtTop = { viewport.isAtTop },
        header = {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "DXVK / VKD3D",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (landscape) {
                    ConfigurationSheetActions(onDismiss, onApply, importing, installingComponent)
                }
            }
        }
    ) { _ ->
        Column(
            Modifier.fillMaxHeight().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DxComponent.entries.forEachIndexed { index, component ->
                    SegmentedButton(
                        selected = tab == component,
                        onClick = { tab = component },
                        shape = SegmentedButtonDefaults.itemShape(index, DxComponent.entries.size, MaterialTheme.shapes.medium),
                        colors = tabColors,
                        label = { Text(component.key) }
                    )
                }
            }
            SequentialScrollColumn(
                Modifier.weight(1f),
                viewport = viewport,
                verticalContentPadding = 6.dp,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                key(component) {
                    InlineVersionPicker(
                        component = component,
                        selected = selected,
                        catalog = versions,
                        installing = installing,
                        expanded = expanded,
                        listState = if (component == DxComponent.DXVK) dxvkVersionsScroll else vkd3dVersionsScroll,
                        onToggle = {
                            expandedComponents = if (expanded) expandedComponents - component else expandedComponents + component
                        },
                        onImport = if (component == DxComponent.DXVK) importDxvk else importVkd3d,
                        importEnabled = !installingComponent,
                        importing = if (component == DxComponent.DXVK) importingDxvk else importingVkd3d,
                        border = cardBorder,
                        onPick = { option ->
                            if (importing) return@InlineVersionPicker
                            if (option.installed) {
                                selectVersion(component, option.value)
                            } else if (!installingComponent && option.value !in completedInstalls[component].orEmpty()) {
                                installRuntime(component.key, option.value) { installed ->
                                    recordInstall(component, option.value, installed)
                                }
                            }
                        }
                    )
                }
                activeDownloads.filter { !expanded || !it.startsWith("${component.key}:") }.forEach { key ->
                    DownloadProgress(key, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (tab == DxComponent.DXVK) DxvkOptions(draft, useVersionRules, showMaliTweaks, cardBorder)
                else Vkd3dOptions(draft, useVersionRules, cardBorder)
            }
            if (!landscape) {
                ConfigurationSheetActions(onDismiss, onApply, importing, installingComponent, Modifier.align(Alignment.End))
            }
        }
    }
}

@Composable
internal fun ConfigurationSheetActions(
    onDismiss: () -> Unit,
    onApply: () -> Unit,
    importing: Boolean = false,
    installing: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onDismiss, enabled = !importing) { Text(uiStr(R.string.l_qm_cancel)) }
        TextButton(onClick = onApply, enabled = !installing) { Text(uiStr(android.R.string.ok)) }
    }
}

// Use the installed package name immediately, while the editor refreshes its catalog.
private fun VersionCatalog.withCompletedInstalls(completed: Map<String, String>): VersionCatalog {
    if (completed.isEmpty()) return this
    return copy(
        all = (all.map { completed[it] ?: it } + completed.values).distinct(),
        installed = installed + completed.values
    )
}

@Composable
private fun InlineVersionPicker(
    component: DxComponent,
    selected: String,
    catalog: VersionCatalog?,
    installing: Set<String>,
    expanded: Boolean,
    listState: LazyListState,
    onToggle: () -> Unit,
    onImport: () -> Unit,
    importEnabled: Boolean,
    importing: Boolean,
    border: BorderStroke?,
    onPick: (ChoiceOption) -> Unit
) {
    val arrowTurn by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (expanded) Motion.tween(MotionKind.VAR_LIST) else Motion.exitTween(MotionKind.VAR_LIST),
        label = "version-list-arrow"
    )
    var headerHeight by remember { mutableIntStateOf(0) }
    val versionHeader: @Composable () -> Unit = {
        ListItem(
            headlineContent = {
                Text(
                    if (selected.isBlank()) uiStr(R.string.l_rt_choose_a_version) else VersionGroups.title(selected, component.key),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingContent = {
                ActionIconSurface(
                    onClick = onImport,
                    enabled = importEnabled,
                    size = 40.dp,
                    contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (importEnabled) 1f else .38f),
                    border = IconButtonDefaults.outlinedIconButtonBorder(importEnabled)
                ) {
                    if (importing) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.FileOpen, contentDescription = uiStr(R.string.l_wrp_install_from_file))
                    }
                }
            },
            trailingContent = {
                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.graphicsLayer { rotationZ = arrowTurn })
            },
            modifier = Modifier.onSizeChanged { headerHeight = it.height }
                .clickable(enabled = catalog != null, onClick = onToggle)
        )
    }
    SettingsCard(border = border) {
        Box(
            Modifier.fillMaxWidth().animateContentSize(
                animationSpec = Motion.tween(MotionKind.VAR_LIST),
                alignment = Alignment.TopStart
            )
        ) {
            if (!expanded || catalog == null) {
                Column {
                    versionHeader()
                    if (catalog == null) {
                        Text(
                            uiStr(R.string.l_ob_loading_component_catalog),
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val context = LocalContext.current
                val installedLabel = uiStr(R.string.l_pre_installed)
                val options = remember(context, selected, catalog, installing, component, installedLabel) {
                    val choices = runtimeVersionOptions(context, selected, catalog, installing, component.key)
                        .map { option ->
                            if (option.installed && (component != DxComponent.VKD3D || isVkd3dEnabled(option.value))) {
                                option.copy(subtitle = listOfNotNull(option.subtitle, installedLabel).joinToString(" · "))
                            } else option
                        }
                    if (component == DxComponent.VKD3D) {
                        choices.sortedBy { it.value.equals("None", ignoreCase = true) }
                    } else choices
                }
                val maxHeight = minOf(220.dp, LocalConfiguration.current.screenHeightDp.dp * 0.42f)
                val headerSpace = with(LocalDensity.current) { headerHeight.toDp() }
                ChoiceList(
                    options = options,
                    selected = selected,
                    onPick = { if (expanded) onPick(it) },
                    modifier = Modifier.heightIn(max = maxHeight + headerSpace + 7.dp),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 6.dp),
                    compactOptions = true,
                    emptyMessage = uiStr(R.string.l_dx_no_downloads),
                    captionStyle = MaterialTheme.typography.bodySmall,
                    optionBorder = border,
                    pinnedHeader = {
                        Surface(color = MaterialTheme.colorScheme.surface) {
                            Column {
                                versionHeader()
                                SettingsDivider()
                            }
                        }
                    },
                    rowHorizontalPadding = 6.dp
                )
            }
        }
    }
}

@Composable
private fun DxvkOptions(draft: DxvkConfigDraft, useVersionRules: Boolean, showMaliTweaks: Boolean, border: BorderStroke?) {
    val asyncMode = dxvkAsyncMode(draft.dxvkVersion)
    SettingsCard(border = border) {
        if (!useVersionRules || asyncMode != DxvkAsyncMode.NONE) {
            SettingToggle("Async", draft["async"] == "1") { draft["async"] = if (it) "1" else "0" }
            SettingsDivider()
        }
        if (!useVersionRules || asyncMode == DxvkAsyncMode.GPL_ASYNC) {
            SettingToggle("Async Cache", draft["asyncCache"] == "1") { draft["asyncCache"] = if (it) "1" else "0" }
            SettingsDivider()
        }
        SettingText("Frame Rate", draft.frameRate) { draft["framerate"] = it.filter(Char::isDigit).take(4) }
        SettingsDivider()
        SettingToggle("Max Frame Latency", draft["maxFrameLatency"] == "1") { draft["maxFrameLatency"] = if (it) "1" else "0" }
        if (showMaliTweaks) {
            SettingsDivider()
            SettingToggle("Mali barrier tweaks", draft["maliTweaks"] != "0") { draft["maliTweaks"] = if (it) "1" else "0" }
        }
    }
}

@Composable
private fun Vkd3dOptions(draft: DxvkConfigDraft, useVersionRules: Boolean, border: BorderStroke?) {
    val level = draft["vkd3dLevel"].ifBlank { "12_1" }
    SettingsCard(border = border) {
        SettingChoice("VKD3D Feature Level", level, if (useVersionRules) vkd3dLevels else vkd3dLevels.take(3)) {
            draft["vkd3dLevel"] = it
        }
        if (useVersionRules && level == "12_2") Text(
            uiStr(R.string.l_ed_12_2_needs_gpu_features_turnip),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}
