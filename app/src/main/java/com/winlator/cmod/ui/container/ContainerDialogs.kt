package com.winlator.cmod.ui.container

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.ui.components.showEdgeToEdge
import com.winlator.cmod.ui.uiStr

internal object ContainerDialogs {
    fun remove(context: Context, name: String, onRemove: () -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            AlertDialog(
                onDismissRequest = window::dismiss,
                icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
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
            AlertDialog(
                onDismissRequest = window::dismiss,
                icon = { Icon(Icons.Outlined.Info, null) },
                title = { Text(container.name) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ContainerInfoFields(container)
                        TextButton(onClick = {
                            window.dismiss()
                            onSaves()
                        }) { Text(uiStr(R.string.l_sv_title)) }
                        TextButton(onClick = {
                            window.dismiss()
                            onRepair()
                        }) { Text(uiStr(R.string.yurn_repair_wine_files)) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_close)) }
                }
            )
        }
    }
}

@Composable
internal fun ContainerInfoFields(container: Container) {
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
