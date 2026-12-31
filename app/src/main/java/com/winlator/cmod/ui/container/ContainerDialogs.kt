package com.winlator.cmod.ui.container

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.ui.components.showEdgeToEdge
import com.winlator.cmod.ui.uiStr

internal object ContainerDialogs {
    fun recover(
        context: Context, id: Int, backup: Container?, runtimes: List<Pair<String, String>>,
        onRecover: (String, String) -> Unit
    ) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            val (runtime, select) = remember { mutableStateOf(backup?.wineVersion.orEmpty()) }
            val (name, rename) = remember { mutableStateOf(backup?.name ?: "Container-$id") }
            AppearanceAlertDialog(
                onDismissRequest = window::dismiss,
                title = { Text(uiStr(R.string.l_ctr_recover_title)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (backup != null) {
                            Text(uiStr(R.string.l_ctr_recover_backup))
                            Text(name)
                            Text(runtime)
                        } else {
                            Text(uiStr(R.string.l_ctr_recover_defaults))
                            OutlinedTextField(value = name, onValueChange = rename, singleLine = true,
                                label = { Text(uiStr(R.string.l_lbl_name)) })
                            if (runtimes.isEmpty()) Text(uiStr(R.string.l_ctr_recover_no_runtime))
                            for ((key, label) in runtimes) {
                                FilterChip(selected = runtime == key, onClick = { select(key) }, label = { Text(label) })
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_cancel)) }
                },
                confirmButton = {
                    Button(enabled = runtime.isNotBlank() && name.isNotBlank(), onClick = {
                        window.dismiss()
                        onRecover(runtime, name)
                    }) { Text(uiStr(R.string.l_sv_restore)) }
                }
            )
        }
    }

    fun registry(context: Context, damaged: List<String>, onRepair: () -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            AppearanceAlertDialog(
                onDismissRequest = window::dismiss,
                title = { Text(uiStr(R.string.l_registry_title)) },
                text = {
                    Text(uiStr(R.string.l_registry_message, damaged.joinToString(", ")),
                        Modifier.verticalScroll(rememberScrollState()))
                },
                dismissButton = {
                    TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_cancel)) }
                },
                confirmButton = {
                    Button(onClick = {
                        window.dismiss()
                        onRepair()
                    }) { Text(uiStr(R.string.l_sv_restore)) }
                }
            )
        }
    }

    fun remove(context: Context, name: String, onRemove: () -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            AppearanceAlertDialog(
                onDismissRequest = window::dismiss,
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                title = { Text(uiStr(R.string.l_cs_remove_container)) },
                text = { Text(uiStr(R.string.l_cs_1_s_and_its_container_files, name)) },
                dismissButton = {
                    TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_cancel)) }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            window.dismiss()
                            onRemove()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFBA1A1A),
                            contentColor = Color.White
                        )
                    ) { Text(uiStr(R.string.l_ctr_remove)) }
                }
            )
        }
    }

    fun info(
        context: Context, container: Container, onRepair: () -> Unit, onSaves: () -> Unit,
        onOpenFolder: () -> Unit, onExport: () -> Unit
    ) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            ContainerInfoDialog(container, window::dismiss, onOpenFolder = {
                window.dismiss()
                onOpenFolder()
            }, onExport = onExport) { first, second ->
                ContainerInfoAction(uiStr(R.string.yurn_repair_wine_files), first, ContainerActionStyle.PRIMARY, Icons.Outlined.Restore) {
                    window.dismiss()
                    onRepair()
                }
                ContainerInfoAction(uiStr(R.string.l_sv_title), second, ContainerActionStyle.SECONDARY, Icons.Outlined.Save) {
                    window.dismiss()
                    onSaves()
                }
            }
        }
    }
}
