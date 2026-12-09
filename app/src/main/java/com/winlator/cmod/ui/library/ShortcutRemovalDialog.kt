package com.winlator.cmod.ui.library

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    fun show(context: Context, question: String, removeFiles: String?, confirm: (Boolean) -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            var withFiles by rememberSaveable { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = window::dismiss,
                title = { Text(uiStr(R.string.l_ctr_remove)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(question)
                        if (removeFiles != null) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .toggleable(value = withFiles, role = Role.Checkbox, onValueChange = { withFiles = it })
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Checkbox(checked = withFiles, onCheckedChange = null)
                                Text(removeFiles, Modifier.weight(1f))
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_cancel)) } },
                confirmButton = {
                    TextButton(onClick = {
                        window.dismiss()
                        confirm(withFiles)
                    }) {
                        Text(uiStr(R.string.l_ctr_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    }
}
