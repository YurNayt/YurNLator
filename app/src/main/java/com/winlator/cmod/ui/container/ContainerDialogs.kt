package com.winlator.cmod.ui.container

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.windowShape
import com.winlator.cmod.ui.theme.windowWallpaper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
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
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)
                    ) { Text(uiStr(R.string.l_ctr_remove)) }
                }
            )
        }
    }

    fun info(context: Context, container: Container, onRepair: () -> Unit, onSaves: () -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            ContainerInfoDialog(container, window::dismiss) {
                ContainerInfoAction(uiStr(R.string.l_sv_title)) {
                    window.dismiss()
                    onSaves()
                }
                ContainerInfoAction(uiStr(R.string.yurn_repair_wine_files)) {
                    window.dismiss()
                    onRepair()
                }
            }
        }
    }
}

@Composable
internal fun ContainerInfoDialog(
    container: Container,
    onDismiss: () -> Unit,
    extraDetails: @Composable () -> Unit = {},
    actions: @Composable () -> Unit
) {
    ContainerActionDialog(onDismiss, details = {
        Text(container.name, style = MaterialTheme.typography.titleLarge)
        ContainerInfoFields(container)
        extraDetails()
    }) {
        actions()
        ContainerInfoAction(uiStr(R.string.l_qm_close), onClick = onDismiss)
    }
}

@Composable
internal fun ContainerActionDialog(
    onDismiss: () -> Unit,
    details: @Composable () -> Unit,
    actions: @Composable () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepDialogFullscreen()
        BoxWithConstraints(Modifier.widthIn(max = 940.dp).fillMaxWidth(.95f)) {
            val gap = if (maxWidth < 480.dp) 10.dp else 20.dp
            val actionWidth = (maxWidth * .32f).coerceIn(124.dp, 244.dp).coerceAtMost(maxWidth * .45f)
            Surface(Modifier.fillMaxWidth().heightIn(max = maxHeight * .92f),
                shape = windowShape(), color = windowFill(MaterialTheme.colorScheme.surface)) {
                Row(Modifier.windowWallpaper().padding(gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        details()
                    }
                    Column(Modifier.width(actionWidth).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        actions()
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContainerInfoAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ContainerInfoFields(container: Container) {
    val fields = listOf(
        uiStr(R.string.yurn_wine_proton) to container.wineVersion.orEmpty(),
        uiStr(R.string.l_bench_resolution) to container.screenSize.orEmpty(),
        uiStr(R.string.graphics_driver) to container.graphicsDriver.orEmpty(),
        uiStr(R.string.dxwrapper) to container.getDXWrapper().orEmpty(),
        uiStr(R.string.l_drv_path) to container.rootDir.absolutePath
    )
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, value) in fields) {
                Column {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
