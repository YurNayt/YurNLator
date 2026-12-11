package com.winlator.cmod.ui.container

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.selectionTileBorder
import com.winlator.cmod.ui.settings.SettingChoiceRow
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.rememberEditorLandscape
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

    val landscape = rememberEditorLandscape()
    val onAspect: (Aspect) -> Unit = { aspect ->
        mode = aspect
        if (aspect != Aspect.CUSTOM) setHeight(heightPx?.takeIf { it in validPixels }?.toString() ?: "720")
    }
    val onWidth: (String) -> Unit = { input ->
        width = input.filter(Char::isDigit).take(5)
        val edited = width.toIntOrNull()
        if (mode != Aspect.CUSTOM && edited != null &&
            (heightPx == null || edited != mode.widthAt(heightPx, displayAspect))) {
            mode = Aspect.CUSTOM
        }
    }
    val onHeight: (String) -> Unit = { setHeight(it.filter(Char::isDigit).take(5)) }
    val apply: () -> Unit = {
        if (valid) {
            onApply("${widthPx}x${heightPx}")
            open = false
        }
    }

    val scroll = rememberScrollState()
    MotionSheet(
        onDismissRequest = { open = false },
        fillWindowWidth = landscape,
        showCloseButtonInBottomSheet = true,
        swipeDismissAtTop = { !scroll.canScrollBackward },
        header = {
            Text(uiStr(R.string.l_lbl_screen_size), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge)
        }
    ) { _ ->
        val body = Modifier.weight(1f, fill = false).fillMaxWidth()
            .imePadding().verticalScroll(scroll).padding(
                start = 16.dp, top = if (landscape) 4.dp else 16.dp, end = 16.dp, bottom = 16.dp
            )
        if (landscape) {
            Row(body, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AspectOptions(mode, displayAspect, vertical = true, modifier = Modifier.weight(1f), onSelect = onAspect)
                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResolutionFields(width, height, onWidth, onHeight)
                    if (mode != Aspect.CUSTOM) PresetOptions(heightPx, grid = true) { setHeight(it.toString()) }
                    Button(onClick = apply, enabled = valid, modifier = Modifier.align(Alignment.End)) {
                        Text(uiStr(R.string.l_qm_apply))
                    }
                }
            }
        } else {
            Column(body, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AspectOptions(mode, displayAspect, vertical = false, modifier = Modifier.fillMaxWidth(), onSelect = onAspect)
                ResolutionFields(width, height, onWidth, onHeight)
                if (mode != Aspect.CUSTOM) PresetOptions(heightPx, grid = false) { setHeight(it.toString()) }
                Button(onClick = apply, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                    Text(uiStr(R.string.l_qm_apply))
                }
            }
        }
    }
}

@Composable
private fun ResolutionFields(width: String, height: String, onWidth: (String) -> Unit, onHeight: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelField(width, onWidth, uiStr(R.string.width), Modifier.weight(1f))
        Text("×", style = MaterialTheme.typography.titleMedium)
        PixelField(height, onHeight, uiStr(R.string.height), Modifier.weight(1f))
    }
}

@Composable
private fun PixelField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value, onValueChange = onChange, modifier = modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}

@Composable
private fun AspectOptions(selected: Aspect, displayAspect: Double, vertical: Boolean, modifier: Modifier,
                          onSelect: (Aspect) -> Unit) {
    val options = listOf(
        Aspect.DISPLAY to uiStr(R.string.yurn_display_aspect),
        Aspect.WIDE to "16:9",
        Aspect.CLASSIC to "4:3",
        Aspect.CUSTOM to uiStr(R.string.yurn_resolution_manual)
    )
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        if (vertical) {
            Column(Modifier.selectableGroup().padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((option, label) in options) {
                    AspectTile(label, option.ratio(displayAspect), selected == option, Modifier.fillMaxWidth(), labelInside = true) {
                        onSelect(option)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup().padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for ((option, label) in options) {
                    AspectTile(label, option.ratio(displayAspect), selected == option, Modifier.weight(1f).fillMaxHeight(),
                        labelInside = false) { onSelect(option) }
                }
            }
        }
    }
}

@Composable
private fun PresetOptions(height: Int?, grid: Boolean, onSelect: (Int) -> Unit) {
    if (grid) {
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val columns = (maxWidth.value / 70f).toInt().coerceIn(2, 5)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (presets in presetHeights.chunked(columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (preset in presets) {
                            PresetTile(preset, height == preset, Modifier.weight(1f)) { onSelect(preset) }
                        }
                        repeat(columns - presets.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (preset in presetHeights) {
                PresetTile(preset, height == preset, Modifier.width(64.dp)) { onSelect(preset) }
            }
        }
    }
}

@Composable
private fun PresetTile(height: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.secondaryContainer else colors.surface,
        border = colors.selectionTileBorder(selected)
    ) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text("${height}p", style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

@Composable
private fun AspectTile(label: String, ratio: Double?, selected: Boolean, modifier: Modifier, labelInside: Boolean,
                       onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(
        selected = selected, onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        border = if (selected) BorderStroke(1.dp, colors.primary) else null
    ) {
        if (labelInside) {
            AspectPreview(label, ratio, foreground)
            return@Surface
        }
        Column(
            Modifier.heightIn(min = 70.dp).padding(horizontal = 3.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
        ) {
            Canvas(Modifier.size(56.dp, 29.dp)) {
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

@Composable
private fun AspectPreview(label: String, ratio: Double?, foreground: Color) {
    val shape = RoundedCornerShape(6.dp)
    val previewRatio = (ratio ?: 2.0).toFloat()
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.width((42f * previewRatio).dp).aspectRatio(previewRatio)
                .background(foreground.copy(alpha = 0.08f), shape)
                .border(1.5.dp, foreground, shape)
                .padding(horizontal = 3.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = foreground, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
