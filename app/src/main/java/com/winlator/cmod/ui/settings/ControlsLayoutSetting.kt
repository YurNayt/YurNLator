package com.winlator.cmod.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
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

@Composable
internal fun ControlsLayoutSetting(selected: String, inherited: String? = null, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { revision++ }
    fun edit(id: Int) = editor.launch(Intent(context, ControlsEditorActivity::class.java).putExtra("profile_id", id))
    val manager = remember(revision, context) { InputControlsManager(context) }
    val profiles = remember(manager) { manager.getProfiles(true).associate { it.id to it.name } }
    val sets = remember(manager) { LayoutSets.all(context).map { it.available(profiles.keys) } }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<LayoutSet?>(null) }
    val disabled = uiStr(R.string.disabled)
    val choices = linkedMapOf("0" to disabled)
    sets.forEach { choices[it.id.toString()] = "▤  " + it.name }
    profiles.forEach { (id, name) -> choices[id.toString()] = name }
    fun resolve(id: String?) = if (id != null && id in choices) id else if (3 in profiles) "3" else "0"
    val parent = resolve(inherited)
    val inherit = inherited != null && selected.isEmpty()
    val effective = if (inherit) parent else resolve(selected)
    val entries = linkedMapOf<String, String>()
    if (inherited != null) entries[""] = uiStr(R.string.l_lbl_as_container) + " · " + choices[parent]
    entries.putAll(choices)
    SettingMappedChoice(uiStr(R.string.l_lbl_controls_profile), if (inherit) "" else effective, entries,
        inline = false, onSelectedId = onSelect)
    val set = sets.find { it.id.toString() == effective }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { creating = true }) {
            Icon(Icons.Outlined.Add, null)
            Text(uiStr(R.string.layout_set_new))
        }
        TextButton(enabled = effective != "0", onClick = {
            if (set != null) editing = set else edit(effective.toInt())
        }) { Text(uiStr(if (set == null) R.string.l_ic_controls_editor else R.string.layout_set_edit)) }
    }
    if (set != null) {
        set.slots.forEachIndexed { index, slot ->
            OutlinedButton(onClick = { edit(slot.id) }, modifier = Modifier.fillMaxWidth()) {
                Text("${index + 1} · ${slot.label}", Modifier.weight(1f))
                Icon(Icons.Outlined.Edit, uiStr(R.string.l_ic_controls_editor))
            }
        }
        Text(uiStr(R.string.layout_existing), style = MaterialTheme.typography.bodySmall)
    }
    if (creating || editing != null) {
        fun close() { creating = false; editing = null }
        LayoutDialog(editing, profiles, sets, onDismiss = { close() }, onDelete = {
            LayoutSets.remove(context, it.id)
            if (!inherit) onSelect(if (inherited == null) "3" else "")
            revision++
            close()
        }) { title, slots ->
            val fresh = InputControlsManager(context)
            val known = fresh.getProfiles(true).map { it.name.lowercase() }.toMutableSet()
            fun create(base: String): Int {
                var name = base
                var suffix = 2
                while (!known.add(name.lowercase())) name = "$base (${suffix++})"
                val p = fresh.createProfile(name)
                val file = ControlsProfile.getProfileFile(context, p.id)
                check(file.isFile && InputControlsManager.loadProfile(context, file)?.id == p.id)
                return p.id
            }
            val result = runCatching {
                if (slots.isEmpty()) create(title) else {
                    val members = slots.map { slot ->
                        if (slot.id > 0) slot else slot.copy(id = create("$title · ${slot.label}"))
                    }
                    val id = editing?.id ?: LayoutSets.newId(context)
                    LayoutSets.save(context, LayoutSet(id, title, members))
                    id
                }
            }.getOrElse {
                Toast.makeText(context, uiStr(R.string.layout_new_failed), Toast.LENGTH_LONG).show()
                return@LayoutDialog
            }
            if (editing == null) onSelect(result.toString())
            revision++
            close()
            if (result > 0) edit(result)
        }
    }
}

@Composable
private fun LayoutDialog(original: LayoutSet?, profiles: Map<Int, String>, sets: List<LayoutSet>,
                         onDismiss: () -> Unit, onDelete: (LayoutSet) -> Unit,
                         onSave: (String, List<LayoutSlot>) -> Unit) {
    var title by remember { mutableStateOf(original?.name.orEmpty()) }
    var grouped by remember { mutableStateOf(original != null) }
    var deleting by remember { mutableStateOf(false) }
    val slots = remember {
        (original?.slots.orEmpty() + List((2 - (original?.slots?.size ?: 0)).coerceAtLeast(0)) {
            LayoutSlot(0, "")
        }).toMutableStateList()
    }
    val sources = linkedMapOf("0" to uiStr(R.string.layout_blank))
    profiles.forEach { (id, name) -> sources[id.toString()] = name }
    val taken = sets.any { it.id != original?.id && it.name.equals(title.trim(), true) } ||
        profiles.values.any { it.equals(title.trim(), true) }
    val duplicates = slots.filter { it.id > 0 }.groupBy { it.id }.any { it.value.size > 1 } ||
        slots.filter { it.label.isNotBlank() }.groupBy { it.label.trim().lowercase() }.any { it.value.size > 1 }
    val reserved = title.contains("template", true) || grouped && slots.any { it.id == 0 && it.label.contains("template", true) }
    val valid = !reserved && title.isNotBlank() && !taken && (!grouped || !duplicates && slots.all { it.label.isNotBlank() })
    AlertDialog(onDismissRequest = onDismiss, title = {
        Text(uiStr(if (original == null) R.string.layout_set_new else R.string.layout_set_edit))
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (original == null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.layout_set), Modifier.weight(1f))
                Switch(grouped, { grouped = it })
            }
            OutlinedTextField(title, { title = it.take(50) }, singleLine = true, isError = taken,
                label = { Text(uiStr(if (grouped) R.string.layout_set_name else R.string.name)) },
                modifier = Modifier.fillMaxWidth())
            if (taken) Text(uiStr(R.string.l_ed_container_name_taken), color = MaterialTheme.colorScheme.error)
            if (reserved) Text(uiStr(R.string.layout_template_name), color = MaterialTheme.colorScheme.error)
            if (grouped) {
                Text(uiStr(R.string.layout_set_tip), style = MaterialTheme.typography.bodySmall)
                slots.forEachIndexed { index, slot ->
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(slot.label, { slots[index] = slot.copy(label = it.take(40)) },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text(uiStr(R.string.layout_member, index + 1)) })
                        if (slots.size > 2) IconButton(onClick = { slots.removeAt(index) }) {
                            Icon(Icons.Outlined.Close, uiStr(R.string.remove))
                        }
                    }
                    SettingMappedChoice(uiStr(R.string.layout_source), slot.id.toString(), sources, inline = false) {
                        val id = it.toInt()
                        val auto = slot.label.isBlank() || slot.label == profiles[slot.id]
                        slots[index] = LayoutSlot(id, if (auto) profiles[id].orEmpty() else slot.label)
                    }
                }
                if (duplicates) Text(uiStr(R.string.layout_unique), color = MaterialTheme.colorScheme.error)
                if (slots.size < LayoutSet.LIMIT) TextButton(onClick = { slots.add(LayoutSlot(0, "")) }) {
                    Icon(Icons.Outlined.Add, null)
                    Text(uiStr(R.string.layout_more))
                }
            }
            if (original != null) TextButton(onClick = { deleting = true }) {
                Text(uiStr(R.string.l_set_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = {
        Button(enabled = valid, onClick = {
            onSave(title.trim(), if (grouped) slots.map { it.copy(label = it.label.trim()) } else emptyList())
        }) { Text(uiStr(if (original == null) R.string.l_cc_create else R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } })
    if (deleting && original != null) AlertDialog(onDismissRequest = { deleting = false },
        text = { Text(uiStr(R.string.layout_set_delete)) },
        confirmButton = { TextButton(onClick = { onDelete(original) }) { Text(uiStr(R.string.l_set_delete)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(uiStr(R.string.cancel)) } })
}
