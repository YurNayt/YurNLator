package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(uiStr(R.string.l_cc_settings_always), modifier = Modifier.weight(1f))
                    IconButton(onClick = onEditSettings) {
                        Icon(Icons.Outlined.Edit, contentDescription = uiStr(R.string.l_cc_edit_settings))
                    }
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
            TextButton(onClick = onCreate, enabled = name.isNotBlank() && !nameTaken) {
                Text(uiStr(R.string.l_cc_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(uiStr(R.string.l_qm_cancel)) }
        }
    )
}
