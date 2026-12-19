package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.ThemedTextButton
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.contents.DriverSource
import com.winlator.cmod.contents.DriverSources

@Composable
internal fun EditDriverSourceDialog(
    source: DriverSource? = null,
    category: String = source?.category ?: "AdrenoTools",
    onDismiss: () -> Unit,
    onSaved: (DriverSource) -> Unit
) {
    val context = LocalContext.current
    var name by remember(source?.id) { mutableStateOf(source?.name.orEmpty()) }
    var link by remember(source?.id) { mutableStateOf(source?.feeds?.firstOrNull()?.describe().orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AppearanceAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(if (source != null) R.string.l_set_edit else if (category == "AdrenoTools") R.string.l_ds_add_driver_author else R.string.component_add_source)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it; error = null },
                    label = { Text(uiStr(R.string.l_lbl_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = link, onValueChange = { link = it; error = null },
                    label = { Text(uiStr(R.string.l_ds_github_owner_repo_or_json_link)) },
                    placeholder = { Text("owner/repo") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Text(
                    uiStr(when (category) {
                        "AdrenoTools" -> R.string.l_ds_every_zip_in_the_repository_s
                        "Wrapper" -> R.string.component_wrapper_hint
                        else -> R.string.component_wcp_hint
                    }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val feed = DriverSources.parseFeed(link)
                if (feed == null) {
                    error = uiStr(R.string.l_ds_use_owner_repo_a_github_com)
                } else {
                    DriverSources.saveCustom(context, source?.id, name, feed, category).onSuccess {
                        onSaved(it)
                        onDismiss()
                    }.onFailure { error = it.message }
                }
            }) { Text(uiStr(if (source == null) R.string.l_lbl_add else R.string.l_set_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.l_qm_cancel)) } }
    )
}

/** Actions for the source selected with a long press. */
@Composable
internal fun DriverSourceActionsDialog(
    source: DriverSource,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    AppearanceAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(source.name) },
        confirmButton = { ThemedTextButton(onClick = onEdit) { Text(uiStr(R.string.l_set_edit)) } },
        dismissButton = { ThemedTextButton(onClick = onRemove) { Text(uiStr(R.string.l_ctr_remove)) } }
    )
}

@Composable
internal fun RemoveDriverSourceDialog(source: DriverSource, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppearanceAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(R.string.l_ds_remove_1_s, source.name)) },
        text = { Text(uiStr(R.string.component_remove_hint)) },
        confirmButton = {
            TextButton(onClick = { DriverSources.removeCustom(context, source.id); onDismiss() }) { Text(uiStr(R.string.l_ctr_remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.l_qm_cancel)) } }
    )
}
