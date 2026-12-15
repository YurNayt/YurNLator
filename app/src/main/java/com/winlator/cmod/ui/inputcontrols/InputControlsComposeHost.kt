package com.winlator.cmod.ui.inputcontrols

import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.settings.LayoutDraft
import com.winlator.cmod.ui.settings.LayoutEditorDialog
import com.winlator.cmod.ui.settings.LayoutEditorState
import android.content.Context
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import com.winlator.cmod.inputcontrols.LayoutSet
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.theme.WinZTheme
import kotlin.math.roundToInt

@Immutable
data class InputProfileItem(val id: Int, val name: String)

@Immutable
data class InputControllerItem(
    val index: Int,
    val name: String,
    val bindings: Int,
    val connected: Boolean
)

@Immutable
data class InputControlsModel(
    val profiles: List<InputProfileItem>,
    val selectedProfileId: Int,
    val selectedSet: LayoutSet?,
    val opacityPercent: Int,
    val controllers: List<InputControllerItem>
)

@Stable
interface InputControlsCallbacks {
    fun onProfileSelected(profileId: Int)
    fun onOpacityChanged(percent: Int)
    fun onProfilesChanged(selected: Int)
    fun onRenameProfile(name: String)
    fun onDuplicateProfile()
    fun onRemoveProfile()
    fun onImportProfile()
    fun onExportProfile()
    fun onOpenEditor()
    fun onOpenLayout(profileId: Int)
    fun onDuplicateLayout(profileId: Int)
    fun onRemoveLayout(profileId: Int)
    fun onOpenController(index: Int)
    fun onRemoveController(index: Int)
}

object InputControlsComposeHost {
    @JvmStatic
    fun create(context: Context, model: InputControlsModel, callbacks: InputControlsCallbacks): ComposeView {
        val modelState = mutableStateOf(model)
        return ComposeView(context).apply {
            tag = modelState
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme { InputControlsScreen(modelState.value, callbacks) } }
        }
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun update(view: View?, model: InputControlsModel) {
        (view?.tag as? MutableState<InputControlsModel>)?.value = model
    }
}

@Composable
private fun InputControlsScreen(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    val editor = remember { LayoutEditorState() }
    val group = model.selectedSet
    var showLayouts by remember(model.selectedProfileId) { mutableStateOf(false) }
    val openEditor: () -> Unit = {
        if (group == null) callbacks.onOpenEditor() else showLayouts = true
    }
    if (showLayouts && group != null) {
        LayoutMenu(group, callbacks, onDismiss = { showLayouts = false }, onEditSet = {
            showLayouts = false
            editor.draft = LayoutDraft(group)
        })
    }
    LayoutEditorDialog(editor,
        onSaved = { id, _ -> callbacks.onProfilesChanged(id) },
        onRemoved = { callbacks.onProfilesChanged(0) },
        onProfilesChanged = { callbacks.onProfilesChanged(model.selectedProfileId) })
    val selectedName = model.profiles.firstOrNull { it.id == model.selectedProfileId }?.name ?: uiStr(R.string.l_ic_select_profile)
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = LocalContext.current as? MainActivity

    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose {
            if (landscape && activity?.resources?.configuration?.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                activity?.setBottomNavigationVisible(true)
                activity?.setMainToolbarVisible(true)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (landscape) LandscapeMainNavigation(activity, activity?.selectedDestination ?: R.id.main_menu_settings, uiStr(R.string.l_set_input_controls))
        if (landscape) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { ProfileSection(model, selectedName, callbacks, editor, openEditor) }
                    item { OpacityCard(model.opacityPercent, callbacks::onOpacityChanged) }
                    item { TransferActions(callbacks) }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            uiStr(R.string.l_ic_external_controllers),
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (model.controllers.isEmpty()) item { EmptyControllers() }
                    else items(model.controllers, key = { "controller-${it.index}-${it.name}" }) { ControllerCard(it, callbacks) }
                }
            }
        } else {
            PortraitContent(model, selectedName, callbacks, editor, openEditor)
        }
    }
}

@Composable
private fun PortraitContent(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks,
                            editor: LayoutEditorState, openEditor: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp + bottomNavigationContentInset()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ProfileSection(model, selectedName, callbacks, editor, openEditor) }
        item { OpacityCard(model.opacityPercent, callbacks::onOpacityChanged) }
        item { TransferActions(callbacks) }
        item {
            Text(
                uiStr(R.string.l_ic_external_controllers),
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (model.controllers.isEmpty()) item { EmptyControllers() }
        else items(model.controllers, key = { "controller-${it.index}-${it.name}" }) { ControllerCard(it, callbacks) }
    }
}

@Composable
private fun ProfileSection(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks,
                           editor: LayoutEditorState, openEditor: () -> Unit) {
    var renaming by rememberSaveable(model.selectedProfileId) { mutableStateOf(false) }
    if (renaming && model.selectedProfileId != 0) {
        RenameProfileDialog(model, model.selectedSet?.name ?: selectedName, onDismiss = { renaming = false }) {
            renaming = false
            callbacks.onRenameProfile(it)
        }
    }
    SettingsCard(title = uiStr(R.string.l_ic_profile)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { ProfilePicker(model, selectedName, callbacks) }
            IconButton(onClick = { renaming = true }, enabled = model.selectedProfileId != 0) {
                Icon(Icons.Outlined.DriveFileRenameOutline, uiStr(R.string.l_fm_rename),
                    tint = if (model.selectedProfileId != 0) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            RoundAction(Icons.Outlined.Add, uiStr(R.string.l_ic_add_profile)) { editor.draft = LayoutDraft(null) }
            Spacer(Modifier.width(10.dp))
            RoundAction(Icons.Outlined.Edit, uiStr(R.string.l_ic_controls_editor), openEditor)
            Spacer(Modifier.width(10.dp))
            RoundAction(Icons.Outlined.ContentCopy, uiStr(R.string.l_ic_duplicate_profile), callbacks::onDuplicateProfile)
            Spacer(Modifier.width(10.dp))
            RoundAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ic_remove_profile), callbacks::onRemoveProfile)
        }
    }
}

@Composable
private fun LayoutMenu(group: LayoutSet, callbacks: InputControlsCallbacks,
                       onDismiss: () -> Unit, onEditSet: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Layers, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            group.slots.forEachIndexed { index, member ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { callbacks.onOpenLayout(member.id) },
                        modifier = Modifier.weight(1f).height(44.dp), shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Text("${index + 1} · ${member.label}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Outlined.Edit, uiStr(R.string.layout_separate))
                    }
                    if (group.slots.size < LayoutSet.LIMIT) {
                        RoundAction(Icons.Outlined.ContentCopy, uiStr(R.string.l_ic_duplicate_profile)) {
                            callbacks.onDuplicateLayout(member.id)
                        }
                    }
                    RoundAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ic_remove_profile)) {
                        callbacks.onRemoveLayout(member.id)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (group.slots.size < LayoutSet.LIMIT) {
                    RoundAction(Icons.Outlined.Add, uiStr(R.string.l_ic_add_profile)) { callbacks.onProfilesChanged(-1) }
                }
                Button(onClick = onEditSet, modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiStr(R.string.layout_set_edit))
                }
            }
            Text(uiStr(R.string.layout_existing), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.l_qm_close)) } })
}

@Composable
private fun TransferActions(callbacks: InputControlsCallbacks) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = callbacks::onImportProfile,
            modifier = Modifier.weight(1f).height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) { Icon(Icons.Outlined.FileDownload, null); Spacer(Modifier.width(8.dp)); Text(uiStr(R.string.l_ic_import)) }
        OutlinedButton(
            onClick = callbacks::onExportProfile,
            modifier = Modifier.weight(1f).height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) { Icon(Icons.Outlined.FileUpload, null); Spacer(Modifier.width(8.dp)); Text(uiStr(R.string.l_ic_export)) }
    }
}

@Composable
private fun RenameProfileDialog(model: InputControlsModel, initial: String,
                                onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length)))
    }
    val name = value.text.trim()
    val taken = model.profiles.any {
        it.id != model.selectedProfileId && it.name.removePrefix("▤  ").equals(name, true)
    }
    val reserved = model.selectedSet != null && name.contains("template", true)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.DriveFileRenameOutline, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(uiStr(R.string.l_fm_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = value, onValueChange = { value = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    label = { Text(uiStr(if (model.selectedSet == null) R.string.profile_name else R.string.layout_set_name)) },
                    isError = taken || reserved
                )
                if (taken || reserved) Text(
                    uiStr(if (taken) R.string.l_ed_container_name_taken else R.string.layout_template_name),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name) }, enabled = name.isNotEmpty() && name != initial && !taken && !reserved) {
                Text(uiStr(R.string.layout_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } }
    )
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun ProfilePicker(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selectedName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.KeyboardArrowDown, null)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.fillMaxWidth(0.82f)) {
            DropdownMenuItem(text = { Text(uiStr(R.string.l_ic_select_profile)) }, onClick = { expanded = false; callbacks.onProfileSelected(0) })
            model.profiles.forEach { profile ->
                DropdownMenuItem(
                    text = { Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { expanded = false; callbacks.onProfileSelected(profile.id) }
                )
            }
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, description) }
    }
}

@Composable
private fun OpacityCard(initialPercent: Int, onOpacityChanged: (Int) -> Unit) {
    var opacity by remember(initialPercent) { mutableFloatStateOf(initialPercent.toFloat()) }
    SettingsCard(title = uiStr(R.string.l_ic_overlay_opacity)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = opacity,
                onValueChange = { opacity = (it / 5f).roundToInt() * 5f },
                onValueChangeFinished = { onOpacityChanged(opacity.roundToInt()) },
                modifier = Modifier.weight(1f), valueRange = 0f..100f, steps = 19
            )
            Spacer(Modifier.width(14.dp))
            Text("${opacity.roundToInt()}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmptyControllers() {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Gamepad, null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(uiStr(R.string.l_ic_no_controllers_connected), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ControllerCard(controller: InputControllerItem, callbacks: InputControlsCallbacks) {
    Surface(
        onClick = { callbacks.onOpenController(controller.index) },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(modifier = Modifier.size(42.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Gamepad, null, tint = if (controller.connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(controller.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(uiStr(R.string.l_ic_bindings_1_s, controller.bindings), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (controller.bindings > 0) IconButton(onClick = { callbacks.onRemoveController(controller.index) }) { Icon(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ic_remove_controller)) }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
    }
}
