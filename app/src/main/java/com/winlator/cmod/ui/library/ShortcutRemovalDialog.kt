package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.theme.windowWallpaper
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.windowShape
import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.showEdgeToEdge
import com.winlator.cmod.ui.uiStr

internal object ShortcutRemovalDialog {
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    fun show(context: Context, question: String, removeFiles: String?, confirm: (Boolean) -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            var withFiles by rememberSaveable { mutableStateOf(false) }
            BasicAlertDialog(onDismissRequest = window::dismiss) {
                Surface(
                    shape = windowShape(),
                    color = windowFill(AlertDialogDefaults.containerColor),
                    tonalElevation = AlertDialogDefaults.TonalElevation
                ) {
                    Column(Modifier.fillMaxWidth().windowWallpaper().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 8.dp)) {
                        Text(
                            uiStr(R.string.l_ctr_remove),
                            style = MaterialTheme.typography.headlineSmall,
                            color = AlertDialogDefaults.titleContentColor
                        )
                        Column(
                            Modifier.weight(1f, fill = false).padding(top = 8.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(question, color = AlertDialogDefaults.textContentColor, style = MaterialTheme.typography.bodyMedium)
                            if (removeFiles != null) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .toggleable(value = withFiles, role = Role.Checkbox, onValueChange = { withFiles = it })
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Checkbox(checked = withFiles, onCheckedChange = null)
                                    Text(removeFiles, Modifier.weight(1f), color = AlertDialogDefaults.textContentColor,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        FlowRow(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_cancel)) }
                            TextButton(onClick = {
                                window.dismiss()
                                confirm(withFiles)
                            }) {
                                Text(uiStr(R.string.l_ctr_remove), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
