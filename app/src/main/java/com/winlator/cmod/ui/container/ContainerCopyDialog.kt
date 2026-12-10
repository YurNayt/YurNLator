package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

@Composable
internal fun ContainerCopyDialog(
    name: String,
    nameTaken: Boolean,
    onNameChanged: (String) -> Unit,
    onCreate: () -> Unit,
    onEditSettings: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(uiStr(R.string.l_cc_title)) },
        text = {
            Column {
                Text(uiStr(R.string.l_cc_description))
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
            TextButton(onClick = onCreate, enabled = name.isNotBlank() && !nameTaken) {
                Text(uiStr(R.string.l_cc_create))
            }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = onEditSettings) { Text(uiStr(R.string.l_cc_edit_settings)) }
                TextButton(onClick = onCancel) { Text(uiStr(R.string.l_qm_cancel)) }
            }
        }
    )
}
