package com.winlator.cmod.ui.inputcontrols

import com.winlator.cmod.ui.theme.ActionIconSurface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.uiStr

object ControlsEditorToolbar {
    @JvmStatic
    fun bind(host: ComposeView, name: String, add: Runnable, settings: Runnable,
             palette: Runnable, remove: Runnable, done: Runnable) {
        host.setContent {
            WinZOverlayTheme {
                var collapsed by rememberSaveable { mutableStateOf(false) }
                val colors = MaterialTheme.colorScheme
                val width = LocalConfiguration.current.screenWidthDp
                Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, colors.outlineVariant)) {
                    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { collapsed = !collapsed }) {
                            Icon(if (collapsed) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp,
                                uiStr(if (collapsed) R.string.l_ic_controls_editor else R.string.l_bench_hide))
                        }
                        if (!collapsed) {
                            if (width >= 420) {
                                Text(name, Modifier.widthIn(max = (width - 330).coerceAtMost(220).dp)
                                    .padding(end = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall)
                            }
                            ActionIconSurface(onClick = add::run, size = 40.dp,
                                color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                                Icon(Icons.Outlined.Add, uiStr(R.string.add))
                            }
                            IconButton(onClick = settings::run) {
                                Icon(Icons.Outlined.Tune, uiStr(R.string.settings))
                            }
                            IconButton(onClick = palette::run) {
                                Icon(Icons.Outlined.Palette, uiStr(R.string.l_ce_scheme_color))
                            }
                            IconButton(onClick = remove::run) {
                                Icon(Icons.Outlined.DeleteOutline, uiStr(R.string.remove), tint = colors.error)
                            }
                            VerticalDivider(Modifier.height(24.dp))
                            IconButton(onClick = done::run) {
                                Icon(Icons.Outlined.Check, uiStr(R.string.l_ed_done), tint = colors.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
