package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerShortcutCopy
import com.winlator.cmod.container.ContainerComponentCopy
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.ui.uiStr

@Composable
internal fun ContainerCopyDialog(
    name: String,
    nameTaken: Boolean,
    copySaves: Boolean,
    copyWindowsComponents: Boolean,
    copyExtraComponents: Boolean,
    copyShortcuts: Boolean,
    onNameChanged: (String) -> Unit,
    onCopySavesChanged: (Boolean) -> Unit,
    onCopyWindowsComponentsChanged: (Boolean) -> Unit,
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
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(uiStr(R.string.l_cc_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(uiStr(R.string.l_cc_description))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Text(uiStr(R.string.l_ed_container_settings), modifier = Modifier.weight(1f))
                    IconButton(onClick = onEditSettings) {
                        Icon(Icons.Outlined.Edit, contentDescription = uiStr(R.string.l_cc_edit_settings))
                    }
                }
                CopyOption(uiStr(R.string.l_cc_saves), copySaves, onCopySavesChanged)
                CopyOption(
                    uiStr(R.string.l_lib_windows_components), copyWindowsComponents, onCopyWindowsComponentsChanged,
                    description = uiStr(R.string.l_cc_components_on_first_launch)
                )
                CopyOption(uiStr(R.string.l_cc_extra_components), copyExtraComponents, onCopyExtraComponentsChanged,
                    description = uiStr(R.string.l_cc_extra_components_description))
                if (copyExtraComponents) {
                    ComponentCopyPreview(componentPreview, deselectedComponents, onComponentSelectionChanged, onRefreshComponents)
                }
                CopyOption(uiStr(R.string.l_cc_game_shortcuts), copyShortcuts, onCopyShortcutsChanged)
                if (copyShortcuts) {
                    ShortcutCopyPreview(shortcutPreview, deselectedShortcuts, onShortcutSelectionChanged, onRefreshShortcuts)
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChanged,
                    label = { Text(uiStr(R.string.l_lbl_container_name)) },
                    singleLine = true,
                    isError = nameTaken,
                    supportingText = if (nameTaken) ({
                        Text(uiStr(R.string.l_ed_container_name_taken), color = MaterialTheme.colorScheme.error)
                    }) else null,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCreate, enabled = name.isNotBlank() && !nameTaken &&
                    (!copyShortcuts || shortcutPreview?.isSuccess == true) &&
                    (!copyExtraComponents || componentPreview?.isSuccess == true)) {
                Text(uiStr(R.string.l_cc_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(uiStr(R.string.l_qm_cancel)) }
        }
    )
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Text(label)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall)
        }
    }
}
