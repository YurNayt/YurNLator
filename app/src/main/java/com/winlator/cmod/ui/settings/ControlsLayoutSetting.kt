package com.winlator.cmod.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.ControlsEditorActivity
import com.winlator.cmod.R
import com.winlator.cmod.inputcontrols.InputControlsManager
import com.winlator.cmod.ui.uiStr

@Composable
internal fun ControlsLayoutSetting(selected: String, inherited: String? = null, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { revision++ }
    val profiles = remember(revision, context) {
        InputControlsManager(context).getProfiles(true).associate { it.id.toString() to it.name }
    }
    val disabled = uiStr(R.string.disabled)
    fun resolve(id: String?) = when {
        id != null && (id == "0" || id in profiles) -> id
        "3" in profiles -> "3"
        else -> "0"
    }
    val parent = resolve(inherited)
    val inherit = inherited != null && selected.isEmpty()
    val effective = if (inherit) parent else resolve(selected)
    val choices = linkedMapOf<String, String>()
    if (inherited != null) choices[""] = uiStr(R.string.l_lbl_as_container) + " · " + (profiles[parent] ?: disabled)
    choices["0"] = disabled
    choices.putAll(profiles)
    SettingMappedChoice(uiStr(R.string.l_lbl_controls_profile), if (inherit) "" else effective, choices, inline = false, onSelectedId = onSelect)
    TextButton(enabled = effective != "0", onClick = {
        editor.launch(Intent(context, ControlsEditorActivity::class.java).putExtra("profile_id", effective.toInt()))
    }) { Text(uiStr(R.string.l_ic_controls_editor)) }
}
