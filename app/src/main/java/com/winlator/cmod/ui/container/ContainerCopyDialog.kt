package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerShortcutCopy
import com.winlator.cmod.container.ContainerComponentCopy
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.ui.uiStr

@Composable
internal fun ContainerCopyDialog(
    sourceName: String,
    name: String,
    nameTaken: Boolean,
    nameChecked: Boolean,
    copySaves: Boolean,
    copyExtraComponents: Boolean,
    copyShortcuts: Boolean,
    onNameChanged: (String) -> Unit,
    onCopySavesChanged: (Boolean) -> Unit,
    onCopyExtraComponentsChanged: (Boolean) -> Unit,
    componentPreview: Result<ContainerComponentCopy.Plan>?,
    deselectedComponents: Set<String>,
    onComponentSelectionChanged: (Set<String>) -> Unit,
    onRefreshComponents: () -> Unit,
    onCopyShortcutsChanged: (Boolean) -> Unit,
    shortcutPreview: Result<ContainerShortcutCopy.Plan>?,
    deselectedShortcuts: Set<String>,
    onShortcutSelectionChanged: (Set<String>) -> Unit,
    onRefreshShortcuts: () -> Unit,
    onCreate: () -> Unit,
    onEditSettings: () -> Unit,
    onCancel: () -> Unit
) {
    ContainerActionDialog(onCancel, uiStr(R.string.l_cc_title), details = {
        Text(uiStr(R.string.l_cc_description), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = name,
            onValueChange = onNameChanged,
            label = { Text(uiStr(R.string.l_lbl_container_name)) },
            singleLine = true,
            isError = nameTaken,
            supportingText = if (nameTaken) ({
                Text(uiStr(R.string.l_ed_container_name_taken), color = MaterialTheme.colorScheme.error)
            }) else null,
            modifier = Modifier.fillMaxWidth()
        )
        Text(uiStr(R.string.ctr_transfer_from, sourceName), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CopyOption(uiStr(R.string.l_cc_saves), copySaves, onCopySavesChanged, uiStr(R.string.ctr_save_folders))
            CopyOption(uiStr(R.string.l_cc_extra_components), copyExtraComponents, onCopyExtraComponentsChanged,
                description = uiStr(R.string.l_cc_extra_components_description))
            if (copyExtraComponents) {
                ComponentCopyPreview(componentPreview, deselectedComponents, onComponentSelectionChanged, onRefreshComponents)
            }
            CopyOption(uiStr(R.string.l_cc_game_shortcuts), copyShortcuts, onCopyShortcutsChanged, uiStr(R.string.ctr_copy_games))
            if (copyShortcuts) {
                ShortcutCopyPreview(shortcutPreview, deselectedShortcuts, onShortcutSelectionChanged, onRefreshShortcuts)
            }
        }
    }, summary = {
        TransferSummary(sourceName, copySaves, copyExtraComponents, copyShortcuts)
    }) { first, middle, last ->
        val canCreate = nameChecked && name.isNotBlank() && !nameTaken &&
            (!copyShortcuts || shortcutPreview?.isSuccess == true) &&
            (!copyExtraComponents || componentPreview?.isSuccess == true)
        ContainerInfoAction(uiStr(R.string.l_cc_create), first, ContainerActionStyle.PRIMARY, Icons.Outlined.Add, canCreate, onCreate)
        ContainerInfoAction(uiStr(R.string.l_set_settings), middle, ContainerActionStyle.SECONDARY, Icons.Outlined.Tune, onClick = onEditSettings)
        ContainerInfoAction(uiStr(R.string.l_qm_cancel), last, ContainerActionStyle.TEXT, onClick = onCancel)
    }
}

@Composable
private fun BoxWithConstraintsScope.TransferSummary(source: String, saves: Boolean, components: Boolean, shortcuts: Boolean) {
    if (maxHeight < 36.dp) return
    val colors = MaterialTheme.colorScheme
    val showRows = maxHeight >= 80.dp
    val showHeading = maxHeight >= 122.dp
    val showSource = !showRows || maxHeight >= 166.dp
    Column(verticalArrangement = Arrangement.spacedBy(if (showHeading) 6.dp else 3.dp)) {
        HorizontalDivider(color = colors.outlineVariant)
        if (showRows) {
            if (showHeading) Text(uiStr(R.string.ctr_transfer), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            for ((id, checked) in listOf(R.string.l_cc_saves to saves, R.string.l_set_components to components,
                R.string.l_cc_game_shortcuts to shortcuts)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(if (checked) Icons.Outlined.Check else Icons.Outlined.Remove, null, Modifier.size(16.dp),
                        tint = if (checked) colors.primary else colors.onSurfaceVariant)
                    Text(uiStr(id), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(uiStr(if (checked) R.string.l_fm_yes else R.string.l_fm_no),
                        color = if (checked) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (showSource) Text(uiStr(R.string.ctr_transfer_from, source), style = MaterialTheme.typography.labelMedium,
            color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ComponentCopyPreview(
    preview: Result<ContainerComponentCopy.Plan>?,
    deselected: Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onRefresh: () -> Unit
) {
    val plan = preview?.getOrNull()
    if (plan == null) {
        Text(uiStr(if (preview == null) R.string.l_cc_components_checking else R.string.l_cc_components_preview_failed))
        if (preview != null) TextButton(onClick = onRefresh) { Text(uiStr(R.string.l_cc_shortcuts_refresh)) }
        return
    }
    if (plan.names.isEmpty()) {
        Text(uiStr(R.string.l_cc_components_none), style = MaterialTheme.typography.bodySmall)
        return
    }
    for (name in plan.names) {
        CopyOption(name, name !in deselected, onCheckedChange = { checked ->
            onSelectionChanged(if (checked) deselected - name else deselected + name)
        })
    }
    if (plan.unsupported.isNotEmpty()) {
        Text(uiStr(R.string.l_cc_components_unsupported, plan.unsupported.joinToString()),
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ShortcutCopyPreview(
    preview: Result<ContainerShortcutCopy.Plan>?,
    deselected: Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onRefresh: () -> Unit
) {
    val plan = preview?.getOrNull()
    if (plan == null) {
        Text(uiStr(if (preview == null) R.string.l_cc_checking_shortcuts else R.string.l_cc_shortcut_preview_failed))
        if (preview != null) TextButton(onClick = onRefresh) { Text(uiStr(R.string.l_cc_shortcuts_refresh)) }
        return
    }
    val selected = plan.without(deselected)
    if (plan.entries.isNotEmpty()) {
        val allKeys = plan.entries.map { it.selectionKey }.toSet()
        val allSelected = selected.entries.size == plan.entries.size
        TextButton(onClick = { onSelectionChanged(if (allSelected) deselected + allKeys else deselected - allKeys) }) {
            Text(uiStr(if (allSelected) R.string.l_cc_shortcuts_clear else R.string.l_cc_shortcuts_select_all))
        }
    }
    val titleCounts = plan.entries.groupingBy { it.title }.eachCount()
    for (entry in plan.entries) {
        val location = entry.drive?.let { "$it:" } ?: "C:\\" + entry.folder.orEmpty().replace('/', '\\')
        val description = if ((titleCounts[entry.title] ?: 0) > 1) "$location · ${entry.filename}" else location
        CopyOption(entry.title, entry.selectionKey !in deselected, onCheckedChange = { checked ->
            onSelectionChanged(if (checked) deselected - entry.selectionKey else deselected + entry.selectionKey)
        }, description = description)
    }
    Text(uiStr(R.string.l_cc_shortcuts_count, selected.entries.size), style = MaterialTheme.typography.bodySmall)
    for (folder in selected.foldersToCopy()) {
        Text("C:\\" + folder.relativePath.replace('/', '\\') + " · " + StringUtils.formatBytes(folder.size),
            style = MaterialTheme.typography.bodySmall)
    }
    if (plan.skipped.isNotEmpty()) {
        Text(uiStr(R.string.l_cc_shortcuts_unavailable, plan.skipped.joinToString()),
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onRefresh) { Text(uiStr(R.string.l_cc_shortcuts_refresh)) }
    }
}

@Composable
private fun CopyOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, description: String? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (checked) colors.primary.copy(alpha = .09f) else colors.surfaceVariant.copy(alpha = .36f),
        border = BorderStroke(1.dp, if (checked) colors.primary else colors.outlineVariant)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}
