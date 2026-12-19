package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.defaultActionShape
import com.winlator.cmod.ui.theme.ThemedIconButton
import com.winlator.cmod.ui.theme.ThemedTextButton
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import com.winlator.cmod.ui.theme.ThemedButton as Button
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.outlined.Edit
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ControlsEditorActivity
import com.winlator.cmod.R
import com.winlator.cmod.inputcontrols.*
import com.winlator.cmod.ui.uiStr

// The controls editor runs in landscape. Keep the draft outside the orientation-specific UI.
internal class LayoutEditorState {
    var draft by mutableStateOf<LayoutDraft?>(null)
}

internal class LayoutDraft(val original: LayoutSet?) {
    var title by mutableStateOf(original?.name.orEmpty())
    var grouped by mutableStateOf(original != null)
    val slots = (original?.slots.orEmpty() + List((2 - (original?.slots?.size ?: 0)).coerceAtLeast(0)) {
        LayoutSlot(0, "")
    }).toMutableStateList()

    fun materialize(index: Int, create: (String) -> Int): Int {
        val slot = slots[index].withProfile(title, create)
        slots[index] = slot
        return slot.id
    }
}

private fun createProfile(context: Context, base: String): Int {
    val manager = InputControlsManager(context)
    val known = manager.getProfiles(true).map { it.name.lowercase() }.toSet()
    var name = base
    var suffix = 2
    while (name.lowercase() in known) name = "$base (${suffix++})"
    val p = manager.createProfile(name)
    val file = ControlsProfile.getProfileFile(context, p.id)
    check(file.isFile && InputControlsManager.loadProfile(context, file)?.id == p.id)
    return p.id
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ControlsLayoutSetting(state: LayoutEditorState, selected: String, inherited: String? = null, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { revision++ }
    fun edit(id: Int) = editor.launch(Intent(context, ControlsEditorActivity::class.java).putExtra("profile_id", id))
    val manager = remember(revision, context) { InputControlsManager(context) }
    val profiles = remember(manager) { manager.getProfiles(true).associate { it.id to it.name } }
    val sets = remember(manager) { LayoutSets.all(context).map { it.available(profiles.keys) } }
    val disabled = uiStr(R.string.disabled)
    val choices = linkedMapOf("0" to disabled)
    sets.forEach { choices[it.id.toString()] = it.name }
    val visible = remember(manager) { manager.visibleProfiles(true) }
    visible.forEach { choices[it.id.toString()] = it.name }
    // Preserve direct assignments saved by older builds until the user picks a different profile.
    listOfNotNull(selected, inherited).forEach { key ->
        key.toIntOrNull()?.let { profiles[it] }?.let { choices[key] = it }
    }
    fun resolve(id: String?) = if (id != null && id in choices) id else if (3 in profiles) "3" else "0"
    val parent = resolve(inherited)
    val inherit = inherited != null && selected.isEmpty()
    val effective = if (inherit) parent else resolve(selected)
    val entries = linkedMapOf<String, String>()
    if (inherited != null) entries[""] = uiStr(R.string.l_lbl_as_container) + " · " + choices[parent]
    entries.putAll(choices)
    val set = sets.find { it.id.toString() == effective }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LayoutChoices(uiStr(R.string.l_lbl_controls_profile), if (inherit) "" else effective, entries, inheritedId = parent, onSelect = onSelect)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThemedTextButton(onClick = { state.draft = LayoutDraft(null) }) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(uiStr(R.string.layout_set_new))
            }
            ThemedTextButton(enabled = effective != "0", onClick = {
                if (set != null) state.draft = LayoutDraft(set) else edit(effective.toInt())
            }) { Text(uiStr(if (set == null) R.string.l_ic_controls_editor else R.string.layout_set_edit)) }
        }
    }
    LayoutEditorDialog(state, onSaved = { id, created ->
        if (created) onSelect(id.toString())
        revision++
    }, onProfilesChanged = { revision++ })
}

@Composable
internal fun LayoutIcon(key: String, inheritedId: String?) {
    if (inheritedId == null) return // The layout source picker also includes a blank template.
    val id = key.ifEmpty { inheritedId }.toIntOrNull() ?: return
    val icon = when {
        id < 0 -> Icons.Outlined.Layers
        id == 0 -> Icons.Outlined.Block
        else -> Icons.Outlined.Gamepad
    }
    Icon(icon, null, Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
}

@Composable
private fun LayoutChoices(label: String, selected: String, entries: Map<String, String>,
                          initiallyExpanded: Boolean = false, inheritedId: String? = null, onSelect: (String) -> Unit) {
    var expanded by remember(selected) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(),
            shape = defaultActionShape) {
            LayoutIcon(selected, inheritedId)
            Text(entries[selected].orEmpty(), Modifier.weight(1f))
            Icon(Icons.Outlined.KeyboardArrowDown, null)
        }
        AnimatedVisibility(expanded) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    entries.forEach { (id, name) ->
                        TextButton(onClick = { expanded = false; onSelect(id) }, modifier = Modifier.fillMaxWidth()) {
                            LayoutIcon(id, inheritedId)
                            Text(name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                            if (id == selected) Icon(Icons.Outlined.Check, null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CopyLayoutDialog(name: String, onDismiss: () -> Unit, onCopy: () -> Unit) {
    AppearanceAlertDialog(onDismissRequest = onDismiss,
        title = { Text(name) },
        text = { Text(uiStr(R.string.do_you_want_to_duplicate_this_profile)) },
        confirmButton = { Button(onClick = { onDismiss(); onCopy() }) { Text(uiStr(R.string.l_ic_duplicate_profile)) } },
        dismissButton = { ThemedTextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } })
}

@Composable
internal fun LayoutEditorDialog(state: LayoutEditorState, onSaved: (Int, Boolean) -> Unit,
                                onProfilesChanged: () -> Unit) {
    val context = LocalContext.current
    state.draft?.let { draft ->
        var revision by remember(draft) { mutableIntStateOf(0) }
        val profiles = remember(draft, revision) {
            val manager = InputControlsManager(context)
            val members = draft.slots.map { it.id }.toSet()
            val hidden = LayoutSets.privateIds(context, manager.getProfiles(true))
            manager.getProfiles(true).filter { it.id !in hidden || it.id in members }.associate { it.id to it.name }
        }
        val sets = remember(draft) { LayoutSets.all(context) }
        fun edit(id: Int) {
            context.startActivity(Intent(context, ControlsEditorActivity::class.java).putExtra("profile_id", id))
        }
        fun close() { state.draft = null }
        fun failed() = Toast.makeText(context, uiStr(R.string.layout_new_failed), Toast.LENGTH_LONG).show()
        LayoutDialog(draft, profiles, sets, onDismiss = { close() }, onEdit = { index ->
            runCatching { draft.materialize(index) { name -> createProfile(context, name).also { LayoutSets.markMember(context, it) } } }
                .onSuccess {
                    revision++
                    onProfilesChanged()
                    edit(it)
                }
                .onFailure { failed() }
        }, onCopy = { index ->
            val slot = draft.slots[index]
            runCatching {
                val manager = InputControlsManager(context)
                val copy = checkNotNull(manager.duplicateProfile(checkNotNull(manager.getProfile(slot.id))))
                LayoutSets.markMember(context, copy.id)
                var n = 2
                var label: String
                do { label = slot.label.take(34) + " (" + n++ + ")" }
                while (draft.slots.any { it.label.equals(label, true) })
                draft.slots.add(LayoutSlot(copy.id, label))
                revision++
                onProfilesChanged()
            }.onFailure { failed() }
        }) {
            val title = draft.title.trim()
            val result = runCatching {
                if (!draft.grouped) createProfile(context, title) else {
                    val members = draft.slots.indices.map { index ->
                        val id = draft.materialize(index) { name -> createProfile(context, name).also { LayoutSets.markMember(context, it) } }
                        LayoutSlot(id, draft.slots[index].label.trim())
                    }
                    val id = draft.original?.id ?: LayoutSets.newId(context)
                    LayoutSets.save(context, LayoutSet(id, title, members))
                    id
                }
            }.getOrElse {
                failed()
                return@LayoutDialog
            }
            onSaved(result, draft.original == null)
            close()
            if (result > 0) edit(result)
        }
    }
}

@Composable
private fun LayoutDialog(draft: LayoutDraft, profiles: Map<Int, String>, sets: List<LayoutSet>,
                         onDismiss: () -> Unit, onEdit: (Int) -> Unit, onCopy: (Int) -> Unit,
                         onSave: () -> Unit) {
    val original = draft.original
    val title = draft.title
    val grouped = draft.grouped
    val slots = draft.slots
    var copying by remember(draft) { mutableIntStateOf(-1) }
    var choosing by remember { mutableIntStateOf(-1) }
    val sources = linkedMapOf("0" to uiStr(R.string.layout_blank))
    profiles.forEach { (id, name) -> sources[id.toString()] = name }
    val taken = sets.any { it.id != original?.id && it.name.equals(title.trim(), true) } ||
        profiles.values.any { it.equals(title.trim(), true) }
    val duplicates = slots.filter { it.id > 0 }.groupBy { it.id }.any { it.value.size > 1 } ||
        slots.filter { it.label.isNotBlank() }.groupBy { it.label.trim().lowercase() }.any { it.value.size > 1 }
    val reserved = title.contains("template", true) || grouped && slots.any { it.id == 0 && it.label.contains("template", true) }
    val valid = !reserved && title.isNotBlank() && !taken && (!grouped || !duplicates && slots.all { it.label.isNotBlank() })
    AppearanceAlertDialog(onDismissRequest = onDismiss, title = {
        Text(uiStr(if (original == null) R.string.layout_set_new else R.string.layout_set_edit))
    }, text = {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (original == null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.layout_set), Modifier.weight(1f))
                Switch(grouped, { draft.grouped = it })
            }
            OutlinedTextField(title, { draft.title = it.take(50) }, singleLine = true, shape = MaterialTheme.shapes.medium, isError = taken,
                label = { Text(uiStr(if (grouped) R.string.layout_set_name else R.string.name)) },
                modifier = Modifier.fillMaxWidth())
            if (taken) Text(uiStr(R.string.l_ed_container_name_taken), color = MaterialTheme.colorScheme.error)
            if (reserved) Text(uiStr(R.string.layout_template_name), color = MaterialTheme.colorScheme.error)
            if (grouped) {
                Text(uiStr(R.string.layout_set_tip), style = MaterialTheme.typography.bodySmall)
                if (original != null) Text(uiStr(R.string.layout_existing), style = MaterialTheme.typography.bodySmall)
                Text(uiStr(R.string.layout_draw_hint), style = MaterialTheme.typography.bodySmall)
                slots.forEachIndexed { index, slot ->
                    HorizontalDivider()
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(slot.label, { slots[index] = slot.copy(label = it.take(40)) },
                            modifier = Modifier.weight(1f), singleLine = true, shape = MaterialTheme.shapes.medium,
                            label = { Text(uiStr(R.string.layout_member, index + 1)) })
                        ThemedIconButton(enabled = slot.id > 0 && slots.size < LayoutSet.LIMIT,
                            onClick = { copying = index }) {
                            Icon(Icons.Outlined.ContentCopy, uiStr(R.string.l_ic_duplicate_profile))
                        }
                        ThemedIconButton(enabled = slots.size > 2, onClick = { choosing = -1; slots.removeAt(index) }) {
                            Icon(Icons.Outlined.DeleteOutline, uiStr(R.string.remove))
                        }
                    }
                    val new = slot.id == 0
                    val canCreate = title.isNotBlank() && slot.label.isNotBlank() && !reserved && !taken &&
                        slots.count { it.label.trim().equals(slot.label.trim(), true) } == 1
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ThemedTextButton(onClick = { onEdit(index) }, enabled = !new || canCreate,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(uiStr(if (new) R.string.layout_draw else R.string.layout_separate))
                        }
                        ThemedTextButton(onClick = { choosing = if (choosing == index) -1 else index },
                            modifier = Modifier.weight(1f)) {
                            Text(uiStr(if (new) R.string.layout_use_existing else R.string.layout_source))
                        }
                    }
                    if (!new) Text(profiles[slot.id].orEmpty(), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (choosing == index) LayoutChoices(uiStr(R.string.layout_source), slot.id.toString(), sources, initiallyExpanded = true) {
                        val id = it.toInt()
                        val auto = slot.label.isBlank() || slot.label == profiles[slot.id]
                        slots[index] = LayoutSlot(id, if (auto) profiles[id].orEmpty() else slot.label)
                        choosing = -1
                    }
                }
                if (duplicates) Text(uiStr(R.string.layout_unique), color = MaterialTheme.colorScheme.error)
                if (slots.size < LayoutSet.LIMIT) ThemedTextButton(onClick = { slots.add(LayoutSlot(0, uiStr(R.string.layout_member_name, slots.size + 1))) }) {
                    Icon(Icons.Outlined.Add, null)
                    Text(uiStr(R.string.layout_more))
                }
                if (slots.any { it.id == 0 }) Text(uiStr(R.string.layout_add_then_edit), style = MaterialTheme.typography.bodySmall)
            }
        }
    }, confirmButton = {
        Button(enabled = valid, onClick = onSave) { Text(uiStr(if (original == null) R.string.l_cc_create else R.string.layout_save)) }
    }, dismissButton = { ThemedTextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } })
    val copyIndex = copying
    if (copyIndex in slots.indices) CopyLayoutDialog(slots[copyIndex].label, { copying = -1 }) { onCopy(copyIndex) }
}
