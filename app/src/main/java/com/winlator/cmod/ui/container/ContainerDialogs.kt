package com.winlator.cmod.ui.container

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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

    fun info(context: Context, container: Container, onRepair: () -> Unit, onSaves: () -> Unit) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            ContainerInfoDialog(container, window::dismiss) { first, middle ->
                ContainerInfoAction(uiStr(R.string.l_sv_title), modifier = first) {
                    window.dismiss()
                    onSaves()
                }
                ContainerInfoAction(uiStr(R.string.yurn_repair_wine_files), modifier = middle) {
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
    actions: @Composable (Modifier, Modifier) -> Unit
) {
    ContainerActionDialog(onDismiss, details = {
        Text(container.name, style = MaterialTheme.typography.titleLarge)
        ContainerInfoFields(container)
        extraDetails()
    }) { first, middle, last ->
        actions(first, middle)
        ContainerInfoAction(uiStr(R.string.l_qm_close), modifier = last, onClick = onDismiss)
    }
}

@Composable
internal fun ContainerActionDialog(
    onDismiss: () -> Unit,
    spreadActions: Boolean = false,
    details: @Composable () -> Unit,
    actions: @Composable (Modifier, Modifier, Modifier) -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepDialogFullscreen()
        val config = LocalConfiguration.current
        val compact = config.smallestScreenWidthDp < 600 && config.screenWidthDp > config.screenHeightDp
        val portrait = config.screenHeightDp > config.screenWidthDp
        val bounds = when {
            portrait -> Modifier.widthIn(max = 600.dp).fillMaxWidth(.90f)
            compact -> Modifier.widthIn(max = 680.dp).fillMaxWidth(.84f)
            else -> Modifier.widthIn(max = 940.dp).fillMaxWidth(.95f)
        }
        BoxWithConstraints(bounds) {
            val gap = if (compact || maxWidth < 480.dp) 10.dp else 20.dp
            val actionWidth = (maxWidth * .32f).coerceIn(124.dp, 140.dp).coerceAtMost(maxWidth * .45f)
            val heightLimit = maxHeight * (if (compact) .80f else .92f)
            Surface(Modifier.fillMaxWidth().heightIn(max = heightLimit),
                shape = windowShape(), color = windowFill(MaterialTheme.colorScheme.surface)) {
                val content = Modifier.windowWallpaper().padding(gap)
                if (portrait) {
                    Column(content, verticalArrangement = Arrangement.spacedBy(gap)) {
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) { details() }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            actions(Modifier.weight(1.15f), Modifier.weight(1.5f), Modifier.weight(1f))
                        }
                    }
                    return@Surface
                }
                Row(
                    modifier = if (spreadActions) content.height(IntrinsicSize.Min) else content,
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)) {
                        details()
                    }
                    val buttons = Modifier.width(actionWidth).align(Alignment.CenterVertically)
                    Column(
                        modifier = (if (spreadActions) buttons.fillMaxHeight() else buttons)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = if (spreadActions) Arrangement.SpaceEvenly
                            else Arrangement.spacedBy(if (compact) 4.dp else 8.dp)
                    ) {
                        val full = Modifier.fillMaxWidth()
                        actions(full, full, full)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContainerInfoAction(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val narrow = LocalConfiguration.current.screenWidthDp < 380
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier,
        contentPadding = PaddingValues(horizontal = if (narrow) 2.dp else 6.dp, vertical = 10.dp)) {
        Text(label, textAlign = TextAlign.Center,
            style = if (narrow) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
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
