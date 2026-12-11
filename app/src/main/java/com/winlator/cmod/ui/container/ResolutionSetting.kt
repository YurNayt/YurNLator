package com.winlator.cmod.ui.container

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.settings.SettingChoiceRow
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.uiStr
import kotlin.math.roundToInt

private enum class Aspect { DISPLAY, WIDE, CLASSIC, CUSTOM }
private val presetHeights = listOf(360, 480, 540, 576, 720, 768, 900, 1024, 1080, 1220)
private val validPixels = 1..Short.MAX_VALUE.toInt()

private fun Aspect.ratio(displayAspect: Double): Double? = when (this) {
    Aspect.DISPLAY -> displayAspect
    Aspect.WIDE -> 16.0 / 9
    Aspect.CLASSIC -> 4.0 / 3
    Aspect.CUSTOM -> null
}

private fun Aspect.widthAt(height: Int, displayAspect: Double): Int? =
    ratio(displayAspect)?.let { ((height * it / 2).roundToInt() * 2).coerceAtLeast(2) }

@Composable
internal fun ResolutionSetting(value: String, onApply: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val resources = LocalContext.current.resources
    val entries = remember(resources) { resources.getStringArray(R.array.screen_size_entries) }
    val metrics = resources.displayMetrics
    val displayAspect = maxOf(metrics.widthPixels, metrics.heightPixels).toDouble() /
        minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
    val pixels = normalizeResolution(value)
    val initialWidth = pixels.substringBefore('x')
    val initialHeight = pixels.substringAfter('x', "")
    val existingAspect = initialHeight.toIntOrNull()?.takeIf { it in validPixels }?.let { height ->
        listOf(Aspect.WIDE, Aspect.CLASSIC, Aspect.DISPLAY).firstOrNull {
            it.widthAt(height, displayAspect) == initialWidth.toIntOrNull()
        }
    } ?: Aspect.CUSTOM
    val shownValue = entries.firstOrNull { normalizeResolution(it) == pixels } ?: when (existingAspect) {
        Aspect.WIDE -> "$pixels (16:9)"
        Aspect.CLASSIC -> "$pixels (4:3)"
        else -> pixels
    }
    SettingChoiceRow("Screen Size", shownValue) { open = true }
    if (!open) return

    var width by rememberSaveable(value) { mutableStateOf(initialWidth) }
    var height by rememberSaveable(value) { mutableStateOf(initialHeight) }
    var mode by rememberSaveable(value) { mutableStateOf(existingAspect) }
    var customHeight by rememberSaveable(value) { mutableStateOf(initialHeight.toIntOrNull() !in presetHeights) }
    val widthPx = width.toIntOrNull()
    val heightPx = height.toIntOrNull()
    val valid = widthPx != null && widthPx in validPixels && heightPx != null && heightPx in validPixels

    fun setHeight(value: String) {
        height = value
        if (mode != Aspect.CUSTOM) {
            width = value.toIntOrNull()?.takeIf { it in validPixels }
                ?.let { mode.widthAt(it, displayAspect)?.toString() }.orEmpty()
        }
    }

    val heightFocus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    MotionSheet(
        onDismissRequest = { open = false },
        showCloseButtonInBottomSheet = true,
        swipeDismissAtTop = { !scroll.canScrollBackward },
        header = {
            Text(uiStr(R.string.l_lbl_screen_size), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge)
        }
    ) { _ ->
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().imePadding().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup().padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for ((option, label) in listOf(
                        Aspect.DISPLAY to uiStr(R.string.yurn_display_aspect),
                        Aspect.WIDE to "16:9",
                        Aspect.CLASSIC to "4:3",
                        Aspect.CUSTOM to uiStr(R.string.yurn_resolution_manual)
                    )) {
                        AspectTile(
                            label, option.ratio(displayAspect), mode == option,
                            Modifier.weight(1f).fillMaxHeight()
                        ) {
                            mode = option
                            if (option != Aspect.CUSTOM) {
                                setHeight(heightPx?.takeIf { it in validPixels }?.toString() ?: "720")
                                customHeight = height.toIntOrNull() !in presetHeights
                            }
                        }
                    }
                }
            }

            val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    width, onValueChange = { input ->
                        width = input.filter(Char::isDigit).take(5)
                        val edited = width.toIntOrNull()
                        if (mode != Aspect.CUSTOM && edited != null &&
                            (heightPx == null || edited != mode.widthAt(heightPx, displayAspect))) {
                            mode = Aspect.CUSTOM
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text(uiStr(R.string.width)) }, singleLine = true, keyboardOptions = keyboard
                )
                Text("×", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    height, onValueChange = { input ->
                        setHeight(input.filter(Char::isDigit).take(5))
                        customHeight = true
                    },
                    modifier = Modifier.weight(1f).focusRequester(heightFocus),
                    label = { Text(uiStr(R.string.height)) }, singleLine = true, keyboardOptions = keyboard
                )
            }

            if (mode != Aspect.CUSTOM) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (preset in presetHeights) {
                            FilterChip(selected = !customHeight && heightPx == preset, onClick = {
                                setHeight(preset.toString())
                                customHeight = false
                            }, label = { Text("${preset}p") })
                        }
                        FilterChip(selected = customHeight, onClick = {
                            customHeight = true
                            heightFocus.requestFocus()
                        }, label = { Text(uiStr(R.string.yurn_resolution_custom_height)) })
                    }
                }
            }
            Button(onClick = {
                if (valid) {
                    onApply("${widthPx}x${heightPx}")
                    open = false
                }
            }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(uiStr(R.string.l_qm_apply)) }
        }
    }
}

@Composable
private fun AspectTile(label: String, ratio: Double?, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(
        selected = selected, onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        border = if (selected) BorderStroke(1.dp, colors.primary) else null
    ) {
        Column(
            Modifier.heightIn(min = 70.dp).padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            Canvas(Modifier.size(40.dp, 23.dp)) {
                val stroke = 1.5.dp.toPx()
                val innerHeight = size.height - 4 * stroke
                val innerWidth = ((ratio ?: 2.0) * innerHeight).toFloat().coerceAtMost(size.width - 4 * stroke)
                drawRoundRect(foreground, topLeft = Offset(stroke, stroke),
                    size = Size(size.width - 2 * stroke, size.height - 2 * stroke),
                    cornerRadius = CornerRadius(4.dp.toPx()), style = Stroke(stroke))
                drawRoundRect(foreground.copy(alpha = 0.4f),
                    topLeft = Offset((size.width - innerWidth) / 2, (size.height - innerHeight) / 2),
                    size = Size(innerWidth, innerHeight), cornerRadius = CornerRadius(2.dp.toPx()))
            }
            Text(label, color = foreground, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        }
    }
}
