package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.components.ChoiceSurface
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.components.MotionSheet

import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.components.GlossaryHelpIcon
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.fexcore.FEXCorePreset
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.core.Cross86Presets
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.components.selectionTileBorder
import org.json.JSONArray
import java.util.Locale

/** Name prefix of the per-container / per-game Custom presets. */
private const val CUSTOM_PREFIX = "Custom · "

private fun displayName(p: PresetInfo, slotName: String) = if (p.name == slotName || p.name.startsWith(CUSTOM_PREFIX)) uiStr(R.string.l_qm_custom) else p.name

/** Box64 and WOWBox64 share their profiles. */
enum class PresetKind(val prefix: String, val defaultId: String) {
    FEXCORE("fexcore", FEXCorePreset.INTERMEDIATE),
    CROSS86(Cross86Presets.PREFIX, Cross86Presets.DEFAULT),
    BOX64("box64", Box64Preset.COMPATIBILITY)
}

private data class PresetInfo(val id: String, val name: String, val custom: Boolean)

private fun presetGroup(name: String): Int = when {
    listOf("TSO", "BARRIER", "STRONGMEM", "ATOMICS", "MMAP", "SPLIT_LOCK", "SMC", "VOLATILE").any { name.contains(it) } -> 1
    listOf("X87", "SIMD", "NAN", "ROUND", "FLAGS", "APFLG", "PARITY", "PRECISE").any { name.contains(it) } -> 2
    listOf("CACHE", "BLOCK", "DYNAREC", "MAXINST", "ENTRY_BUDGET", "FUSE_MEMORY").any { name.contains(it) } -> 3
    name.endsWith("_STATS") -> 4
    else -> 0
}

private data class PresetVar(
    val name: String,
    val choices: List<String>,
    val toggle: Boolean,
    val text: Boolean,
    val default: String,
    val help: String?
)

/** Read / write presets of one kind through the existing managers. */
private class PresetStore(val context: Context, val kind: PresetKind) {
    fun list(): List<PresetInfo> = when (kind) {
        PresetKind.CROSS86 -> Cross86Presets.builtins.map { PresetInfo(it.key, it.value, false) } +
            Box64PresetManager.getPresets(kind.prefix, context).filter { it.isCustom }.map { PresetInfo(it.id, it.name, true) }
        PresetKind.FEXCORE -> FEXCorePresetManager.getPresets(context).map { PresetInfo(it.id, it.name, it.id.startsWith(FEXCorePreset.CUSTOM)) }
        PresetKind.BOX64 -> Box64PresetManager.getPresets(kind.prefix, context).map { PresetInfo(it.id, it.name, it.isCustom) }
    }

    fun values(id: String): EnvVars = when (kind) {
        PresetKind.CROSS86 -> Cross86Presets.values(context, id)
        PresetKind.FEXCORE -> FEXCorePresetManager.getEnvVars(context, id)
        PresetKind.BOX64 -> Box64PresetManager.getEnvVars(kind.prefix, context, id)
    }

    fun nextId(): String = when (kind) {
        PresetKind.FEXCORE -> FEXCorePreset.CUSTOM + "-" + FEXCorePresetManager.getNextPresetId(context)
        PresetKind.CROSS86, PresetKind.BOX64 -> Box64Preset.CUSTOM + "-" + Box64PresetManager.getNextPresetId(context, kind.prefix)
    }

    /** id = null creates a new custom preset (its id is [nextId] taken just before). */
    fun save(id: String?, name: String, env: EnvVars) = when (kind) {
        PresetKind.FEXCORE -> FEXCorePresetManager.editPreset(context, id, name, env)
        PresetKind.CROSS86, PresetKind.BOX64 -> Box64PresetManager.editPreset(kind.prefix, context, id, name, env)
    }

    fun remove(id: String) = when (kind) {
        PresetKind.FEXCORE -> FEXCorePresetManager.removePreset(context, id)
        PresetKind.CROSS86, PresetKind.BOX64 -> Box64PresetManager.removePreset(kind.prefix, context, id)
    }

    fun variables(): List<PresetVar> = runCatching {
        val data = JSONArray(FileUtils.readString(context, "${kind.prefix}_env_vars.json"))
        (0 until data.length()).map { i ->
            val o = data.getJSONObject(i)
            val name = o.getString("name")
            val arr = o.getJSONArray("values")
            val suffix = when (kind) {
                PresetKind.FEXCORE -> name.replace("FEX_", "")
                PresetKind.CROSS86 -> name.removePrefix("CROSS86_")
                PresetKind.BOX64 -> name.replace("BOX64_", "")
            }.lowercase(Locale.ENGLISH)
            PresetVar(
                name = name,
                choices = (0 until arr.length()).map { arr.getString(it) },
                toggle = o.optBoolean("toggleSwitch", false),
                text = o.optBoolean("editText", false),
                default = o.optString("defaultValue"),
                help = StringUtils.getString(context, "${kind.prefix}_env_var_help__$suffix")
            )
        }
    }.getOrDefault(emptyList())
}

/**
 * Preset row in container / game settings. Opens a GameHub-style sheet: every preset
 * (built-in and your own) in a row on top, all of the chosen preset's settings below,
 * editable in place. Editing a built-in preset makes your own copy and selects it;
 * your own presets save as you change them.
 */
@Composable
fun SettingPresetChoice(
    label: String,
    kind: PresetKind,
    selectedId: String,
    /** Whose Custom preset this is: "container-3", "game-Doom"… (one Custom per container / game). */
    scope: String,
    /** Keep the auto-generated per-scope edit copy usable, but out of the selectable preset list. */
    hideAutoScopedCustom: Boolean = false,
    crossRevision: String? = null,
    settingsRow: Boolean = false,
    onSelected: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember(kind) { PresetStore(context, kind) }
    var revision by remember { mutableIntStateOf(0) }
    // "," and "|" separate stored presets, so they can't be part of the name.
    val slotName = remember(scope) { CUSTOM_PREFIX + scope.replace(Regex("[,|]+"), "") }
    // Other containers' / games' Custom presets are hidden here.
    val presets = remember(kind, revision, slotName, selectedId) {
        store.list().filter { !it.name.startsWith(CUSTOM_PREFIX) || it.name == slotName || (kind == PresetKind.CROSS86 && it.id == selectedId) }
    }
    val current = presets.firstOrNull { it.id == selectedId }
    var open by remember { mutableStateOf(false) }

    if (settingsRow) {
        var deleting by remember { mutableStateOf<PresetInfo?>(null) }
        PresetChoiceRow(
            title = label,
            choices = presets.map { SettingChoice(it.id, displayName(it, slotName)) },
            selectedId = selectedId,
            kind = kind.prefix,
            onSelected = onSelected,
            canRemove = current?.custom == true,
            onAction = { _, id, action ->
                when (action) {
                    "edit" -> open = true
                    "remove" -> deleting = current
                    "add", "duplicate" -> {
                        val source = if (action == "add") kind.defaultId else id
                        val newId = store.nextId()
                        val name = if (action == "add") "My preset" else displayName(current ?: presets.first(), slotName) + " (2)"
                        store.save(null, name, store.values(source))
                        revision++
                        onSelected(newId)
                        open = true
                    }
                }
            }
        )
        deleting?.let { preset ->
            PresetDeleteDialog(preset, slotName, onDismiss = { deleting = null }) {
                store.remove(preset.id)
                onSelected(kind.defaultId)
                revision++
            }
        }
    } else Box(Modifier.fillMaxWidth()) {
        Surface(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SettingSelection(L10nDict.t(label), current?.let {
                        if (it.custom) displayName(it, slotName) else presetLabel(it.id, it.name)
                    } ?: selectedId, forceBadge = true)
                    Text(
                        if (current?.custom == true) uiStr(R.string.l_pre_your_preset_tap_to_edit) else uiStr(R.string.l_pre_tap_to_see_and_change_its),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GlossaryHelpIcon(label)
            }
        }
    }

    if (open) {
        PresetSheet(label, store, presets, current?.id ?: kind.defaultId, slotName, revision,
            hideAutoScopedCustom,
            crossRevision,
            onChanged = { revision++ },
            onSelected = onSelected,
            onDismiss = { open = false })
    }
}

@Composable
private fun PresetSheet(
    title: String,
    store: PresetStore,
    presets: List<PresetInfo>,
    selectedId: String,
    slotName: String,
    revision: Int,
    hideAutoScopedCustom: Boolean,
    crossRevision: String?,
    onChanged: () -> Unit,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val variables = remember(store) { store.variables() }
    val preset = presets.firstOrNull { it.id == selectedId } ?: presets.firstOrNull()
    // Values of the shown preset: all known variables, the preset's value or the default.
    val values = remember(preset?.id, revision) {
        val env = preset?.let { store.values(it.id) }
        variables.associate { v -> v.name to (env?.takeIf { e -> e.has(v.name) }?.get(v.name) ?: v.default) }
    }
    var name by remember(preset?.id) { mutableStateOf(preset?.name.orEmpty()) }
    var help by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selectablePresets = if (hideAutoScopedCustom) presets.filterNot { it.name == slotName } else presets

    fun envOf(map: Map<String, String>) = EnvVars().apply {
        map.forEach { (k, v) -> if (store.kind != PresetKind.CROSS86 || v != "Auto") put(k, v) }
    }

    /**
     * Apply one change. Your presets (and Custom) save directly. A built-in preset is
     * not touched: its values plus this change go to this container's / game's Custom
     * preset, which is then selected (GameHub style).
     */
    fun change(varName: String, value: String) {
        val p = preset ?: return
        val updated = values + (varName to value)
        if (p.custom && (!p.name.startsWith(CUSTOM_PREFIX) || p.name == slotName)) {
            store.save(p.id, if (p.name == slotName) slotName else name.ifBlank { p.name }, envOf(updated))
        } else {
            val slot = presets.firstOrNull { it.name == slotName }
            if (slot != null) {
                store.save(slot.id, slotName, envOf(updated))
                onSelected(slot.id)
            } else {
                val newId = store.nextId()
                store.save(null, slotName, envOf(updated))
                onSelected(newId)
            }
        }
        onChanged()
    }

    val ru = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "ru"
    val titles = if (ru) listOf("Процессор и совместимость", "Память и синхронизация", "Точность вычислений", "Трансляция и кеш", "Диагностика")
        else listOf("CPU and compatibility", "Memory and synchronization", "Arithmetic precision", "Translation and cache", "Diagnostics")
    val grouped = remember(variables, crossRevision) {
        variables.filterNot { crossRevision != "c250de87" && it.name == "CROSS86_USE_HARDWARE_APFLG" }
            .groupBy { presetGroup(it.name) }.toSortedMap()
    }
    MotionSheet(onDismissRequest = onDismiss, header = {
        Text(L10nDict.t(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp))
    }) { _ ->
        KeepDialogFullscreen()
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Presets in a row: built-in first, then yours, then "+ New".
            item(key = "presets") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
                    items(selectablePresets, key = { it.id }) { p ->
                        val sel = p.id == preset?.id
                        ChoiceSurface(
                            onClick = { onSelected(p.id) },
                            color = if (sel) scheme.primary else scheme.surface,
                            contentColor = if (sel) scheme.onPrimary else scheme.onSurface,
                            border = scheme.selectionTileBorder(sel)
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!p.custom) {
                                    Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(displayName(p, slotName), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                        }
                    }
                    item(key = "+new") {
                        ChoiceSurface(
                            onClick = {
                                val newId = store.nextId()
                                store.save(null, "My preset", envOf(values))
                                onSelected(newId)
                                onChanged()
                            },
                            color = scheme.surface,
                            border = BorderStroke(1.dp, scheme.outlineVariant)
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(uiStr(R.string.l_pre_new), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
            item(key = "hint") {
                Text(
                    when {
                        preset?.name == slotName && slotName == CUSTOM_PREFIX + "settings" ->
                            uiStr(R.string.l_pre_your_preset_changes_are_saved_right)
                        preset?.name == slotName -> uiStr(if (slotName.contains("game-")) R.string.l_pre_custom_for_this_game_changes_are else R.string.l_pre_custom_container)
                        preset?.custom == true -> uiStr(R.string.l_pre_your_preset_changes_are_saved_right)
                        else -> uiStr(R.string.l_pre_built_in_preset_change_any_setting)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                )
            }
            if (preset?.custom == true && !preset.name.startsWith(CUSTOM_PREFIX)) {
                item(key = "name") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it.replace(Regex("[,|]+"), "")
                                if (name.isNotBlank()) { store.save(preset.id, name, envOf(values)); onChanged() }
                            },
                            label = { Text(uiStr(R.string.l_lbl_name)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.DeleteOutline, uiStr(R.string.l_pre_delete_preset)) }
                    }
                }
            }
            grouped.forEach { (group, entries) ->
                item("category/$group") { DriverSection(titles[group]) }
                items(entries, key = { it.name }) { v ->
                    VariableCard(v, values[v.name] ?: v.default, onHelp = { help = v.help }) { change(v.name, it) }
                }
            }
        }
    }

    help?.let { text ->
        AppearanceAlertDialog(onDismissRequest = { help = null }, confirmButton = { TextButton(onClick = { help = null }) { Text("OK") } }, text = { Text(text) })
    }
    if (confirmDelete && preset != null) {
        PresetDeleteDialog(preset, slotName, onDismiss = { confirmDelete = false }) {
            store.remove(preset.id)
            onSelected(store.kind.defaultId)
            onChanged()
        }
    }
}

@Composable
private fun PresetDeleteDialog(preset: PresetInfo, slotName: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AppearanceAlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(uiStr(R.string.l_pre_delete_1_s, displayName(preset, slotName))) },
        text = { Text(uiStr(R.string.l_pre_containers_and_games_using_it_switch)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onDelete()
            }) { Text(uiStr(R.string.l_set_delete)) }
        },
        dismissButton = { TextButton(onClick = { onDismiss() }) { Text(uiStr(R.string.l_qm_cancel)) } }
    )
}

/** One variable, compact: switch for on/off, value chips for a few choices, text for free input. */
@Composable
private fun VariableCard(v: PresetVar, value: String, onHelp: () -> Unit, onChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = scheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, scheme.outlineVariant))
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    v.name.removePrefix("FEX_").removePrefix("BOX64_").removePrefix("CROSS86_"),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!v.help.isNullOrBlank()) {
                    IconButton(onClick = onHelp, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.HelpOutline, uiStr(R.string.l_pre_help), Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                    }
                }
                if (v.toggle) Switch(checked = value == "1", onCheckedChange = { onChange(if (it) "1" else "0") })
            }
            when {
                v.toggle -> Unit
                v.text -> {
                    var text by remember(value) { mutableStateOf(value) }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; if (it.isNotBlank()) onChange(it.trim()) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    )
                }
                // Plain clickable boxes, not Surface(onClick): that one pads every chip out to a
                // 48 dp touch target while drawing only the text's size, which spread 0 / 1 / 2 far
                // apart. Unselected chips get a light fill and outline (any theme: tinted onSurface).
                else -> LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(6.dp)
                ) {
                    items(v.choices, key = { it }) { c ->
                        val sel = c == value
                        val shape = MaterialTheme.shapes.medium
                        val border = appearanceBorder(scheme.selectionTileBorder(sel))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 40.dp)
                                .appearanceSurfaceEffect(shape)
                                .clip(shape)
                                .background(if (sel) scheme.primary else scheme.onSurface.copy(alpha = 0.11f))
                                .then(if (border == null) Modifier else Modifier.border(border, shape))
                                .clickable(role = Role.RadioButton) { if (!sel) onChange(c) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (c == "Auto" && v.name.startsWith("CROSS86_")) uiStr(R.string.l_qm_auto) else c,
                                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                color = if (sel) scheme.onPrimary else scheme.onSurface,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
