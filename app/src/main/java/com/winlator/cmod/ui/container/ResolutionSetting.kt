package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.uiStr
import kotlin.math.roundToInt

private enum class Aspect { DISPLAY, WIDE, CLASSIC, CUSTOM }
private val presetHeights = listOf(360, 480, 540, 576, 720, 768, 900, 1024, 1080, 1220)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResolutionSetting(value: String, onApply: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = uiStr(R.string.l_bench_resolution)
    Surface(onClick = { open = true }, color = Color.Transparent) {
        ListItem(
            headlineContent = { Text(title) },
            leadingContent = { Icon(Icons.Outlined.DesktopWindows, null) },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(value.replace('x', '×'))
                    Icon(Icons.Outlined.ChevronRight, null)
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
    if (!open) return

    val metrics = LocalContext.current.resources.displayMetrics
    val displayAspect = maxOf(metrics.widthPixels, metrics.heightPixels).toDouble() /
        minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
    fun widthAt(mode: Aspect, height: Int): Int {
        val aspect = when (mode) {
            Aspect.DISPLAY -> displayAspect
            Aspect.WIDE -> 16.0 / 9
            Aspect.CLASSIC -> 4.0 / 3
            Aspect.CUSTOM -> return 0
        }
        return (height * aspect / 2).roundToInt() * 2
    }

    var width by rememberSaveable(value) { mutableStateOf(value.substringBefore('x')) }
    var height by rememberSaveable(value) { mutableStateOf(value.substringAfter('x', "")) }
    var mode by rememberSaveable(value) {
        val h = height.toIntOrNull()
        val w = width.toIntOrNull()
        mutableStateOf(Aspect.entries.firstOrNull {
            it != Aspect.CUSTOM && h != null && h in presetHeights && widthAt(it, h) == w
        } ?: Aspect.CUSTOM)
    }
    fun setHeight(value: String) {
        height = value
        if (mode != Aspect.CUSTOM) {
            width = value.toIntOrNull()?.let { widthAt(mode, it).toString() }.orEmpty()
        }
    }
    val valid = listOf(width, height).all { (it.toIntOrNull() ?: 0) in 1..Short.MAX_VALUE.toInt() }
    val scroll = rememberScrollState()
    MotionSheet(onDismissRequest = { open = false }, showCloseButtonInBottomSheet = true,
        swipeDismissAtTop = { !scroll.canScrollBackward },
        header = { Text(title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge) }
    ) { _ ->
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().imePadding().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("$width × $height", style = MaterialTheme.typography.headlineMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((option, label) in listOf(
                    Aspect.DISPLAY to uiStr(R.string.yurn_display_aspect),
                    Aspect.WIDE to "16:9", Aspect.CLASSIC to "4:3",
                    Aspect.CUSTOM to uiStr(R.string.l_lbl_custom_resolution)
                )) {
                    FilterChip(selected = mode == option, onClick = {
                        mode = option
                        if (option != Aspect.CUSTOM) {
                            val h = height.toIntOrNull()?.takeIf { it in 1..Short.MAX_VALUE.toInt() } ?: 720
                            setHeight(h.toString())
                        }
                    }, label = { Text(label) })
                }
            }
            if (mode != Aspect.CUSTOM) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in presetHeights) {
                        FilterChip(selected = height.toIntOrNull() == preset, onClick = {
                            setHeight(preset.toString())
                        }, label = { Text("${preset}p") })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(width, { width = it.filter(Char::isDigit).take(5) },
                    Modifier.weight(1f), label = { Text(uiStr(R.string.width)) }, singleLine = true,
                    readOnly = mode != Aspect.CUSTOM,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(height, { setHeight(it.filter(Char::isDigit).take(5)) },
                    Modifier.weight(1f), label = { Text(uiStr(R.string.height)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Button(onClick = {
                onApply("${width.toInt()}x${height.toInt()}")
                open = false
            }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(uiStr(R.string.l_qm_apply)) }
        }
    }
}
