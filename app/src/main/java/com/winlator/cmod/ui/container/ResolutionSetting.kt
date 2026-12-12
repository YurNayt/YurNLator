package com.winlator.cmod.ui.container

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.StableInputSheet
import com.winlator.cmod.ui.components.selectionTileBorder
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

private fun Aspect.previewRatio(displayAspect: Double): Double? =
    if (this == Aspect.DISPLAY) null else ratio(displayAspect)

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

    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val widePanel = configuration.screenWidthDp >= 600 &&
        (configuration.smallestScreenWidthDp >= 600 || landscape && configuration.screenWidthDp >= 840)
    val sideBySide = landscape && !widePanel
    val tabletLandscape = widePanel && landscape && configuration.smallestScreenWidthDp >= 600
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
    val aspectScroll = rememberScrollState()
    StableInputSheet(
        onDismissRequest = { open = false },
        landscape = landscape,
        minimumHeight = 180.dp,
        landscapeBottomPadding = 0.dp,
        landscapeMinWidth = if (widePanel) 600.dp else 0.dp,
        landscapeMaxWidth = if (widePanel) 960.dp else Dp.Infinity,
        swipeDismissAtTop = { !scroll.canScrollBackward && (!(sideBySide || tabletLandscape) || !aspectScroll.canScrollBackward) },
        header = {
            Text(uiStr(R.string.l_lbl_screen_size), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge)
        }
    ) { _ ->
        // Read the IME inset from the sheet window, where the focused field lives.
        val ime = WindowInsets.ime
        val density = LocalDensity.current
        val keyboardOpen by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
        if (widePanel) {
            WideResolutionPanel(
                mode = mode,
                displayAspect = displayAspect,
                width = width,
                height = height,
                valid = valid,
                keyboardOpen = keyboardOpen,
                landscape = landscape,
                scroll = scroll,
                aspectScroll = aspectScroll.takeIf { tabletLandscape },
                onAspect = onAspect,
                onWidth = onWidth,
                onHeight = onHeight,
                onPreset = { setHeight(it.toString()) },
                onApply = apply
            )
        } else if (sideBySide) {
            Row(
                Modifier.weight(1f).fillMaxWidth()
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AspectOptions(mode, displayAspect, modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalScroll = aspectScroll, onSelect = onAspect)
                Column(Modifier.weight(3f).fillMaxHeight()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ResolutionFields(width, height, onWidth, onHeight)
                        if (mode != Aspect.CUSTOM) PresetOptions(heightPx, grid = true) { setHeight(it.toString()) }
                    }
                    if (!keyboardOpen) {
                        Button(onClick = apply, enabled = valid, modifier = Modifier.align(Alignment.End).padding(top = 16.dp)) {
                            Text(uiStr(R.string.l_qm_apply))
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AspectOptions(mode, displayAspect, modifier = Modifier.fillMaxWidth(), onSelect = onAspect)
                ResolutionFields(width, height, onWidth, onHeight)
                if (mode != Aspect.CUSTOM) PresetOptions(heightPx, grid = false) { setHeight(it.toString()) }
                if (!landscape || !keyboardOpen) {
                    Button(onClick = apply, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                        Text(uiStr(R.string.l_qm_apply))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.WideResolutionPanel(
    mode: Aspect,
    displayAspect: Double,
    width: String,
    height: String,
    valid: Boolean,
    keyboardOpen: Boolean,
    landscape: Boolean,
    scroll: ScrollState,
    aspectScroll: ScrollState?,
    onAspect: (Aspect) -> Unit,
    onWidth: (String) -> Unit,
    onHeight: (String) -> Unit,
    onPreset: (Int) -> Unit,
    onApply: () -> Unit
) {
    val previewWidth = width.toIntOrNull()?.takeIf { valid }
    val previewHeight = height.toIntOrNull()?.takeIf { valid }
    val controls: @Composable () -> Unit = {
        ResolutionFields(width, height, onWidth, onHeight)
        if (mode != Aspect.CUSTOM) {
            WideResolutionPresets(mode, displayAspect, height.toIntOrNull(), onPreset)
        }
    }
    Column(
        Modifier.weight(1f, fill = landscape).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
    ) {
        if (aspectScroll != null) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
                val aspectColumnWidth = (maxWidth * 0.23f).coerceIn(120.dp, 180.dp)
                Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    AspectOptions(
                        mode, displayAspect,
                        modifier = Modifier.width(aspectColumnWidth).fillMaxHeight(),
                        verticalScroll = aspectScroll,
                        verticalPreviewHeight = 56.dp,
                        onSelect = onAspect
                    )
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ResolutionPreview(
                            mode, displayAspect, previewWidth, previewHeight,
                            Modifier.fillMaxWidth(), frameAreaHeight = 108.dp
                        )
                        controls()
                    }
                }
            }
        } else {
            Row(
                Modifier.weight(1f, fill = landscape).fillMaxWidth().verticalScroll(scroll).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                Column(
                    Modifier.weight(0.58f),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((aspect, label) in aspectLabels()) {
                            val selected = mode == aspect
                            val colors = MaterialTheme.colorScheme
                            Surface(
                                selected = selected,
                                onClick = { onAspect(aspect) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) colors.secondaryContainer else colors.surface,
                                border = colors.selectionTileBorder(selected)
                            ) {
                                Box(Modifier.padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                    controls()
                }
                ResolutionPreview(
                    mode, displayAspect,
                    previewWidth, previewHeight,
                    Modifier.weight(0.42f)
                )
            }
        }
        if (!keyboardOpen) {
            Button(onClick = onApply, enabled = valid, modifier = Modifier.align(Alignment.End).padding(top = 12.dp)) {
                Text(uiStr(R.string.l_qm_apply))
            }
        }
    }
}

@Composable
private fun WideResolutionPresets(mode: Aspect, displayAspect: Double, height: Int?, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth >= 390.dp) 5 else 4
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (presets in presetHeights.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in presets) {
                        val totalWidth = mode.widthAt(preset, displayAspect)
                        PresetTile(
                            preset, height == preset, Modifier.weight(1f).height(54.dp),
                            dimensions = totalWidth?.let { "${it}×${preset}" }
                        ) { onSelect(preset) }
                    }
                    repeat(columns - presets.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ResolutionPreview(
    mode: Aspect, displayAspect: Double, width: Int?, height: Int?, modifier: Modifier,
    frameAreaHeight: Dp = 132.dp
) {
    val colors = MaterialTheme.colorScheme
    val hasResolution = width != null && height != null
    val ratio = if (width != null && height != null) width.toDouble() / height else mode.ratio(displayAspect) ?: 16.0 / 9
    val frameRatio = ratio.coerceIn(0.85, 2.6).toFloat()
    val aspect = when (mode) {
        Aspect.DISPLAY -> uiStr(R.string.yurn_display_aspect)
        Aspect.WIDE -> "16:9"
        Aspect.CLASSIC -> "4:3"
        Aspect.CUSTOM -> uiStr(R.string.yurn_resolution_preview_custom)
    }

    Surface(modifier, shape = RoundedCornerShape(16.dp), color = colors.surfaceVariant) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(uiStr(R.string.yurn_resolution_preview), style = MaterialTheme.typography.titleSmall)
            BoxWithConstraints(Modifier.fillMaxWidth().height(frameAreaHeight), contentAlignment = Alignment.Center) {
                val frameWidth = minOf(maxWidth, maxHeight * frameRatio)
                val frameHeight = minOf(maxHeight, frameWidth / frameRatio)
                Surface(
                    modifier = Modifier.width(frameWidth).height(frameHeight),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surface,
                    border = colors.selectionTileBorder(true)
                ) {
                    Column(
                        Modifier.padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (hasResolution) "$width × $height" else "—",
                            style = if (frameWidth >= 156.dp) MaterialTheme.typography.titleLarge
                                else MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(aspect, style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
            }
            if (width != null && height != null) {
                val pixels = width.toLong() * height
                val load = when {
                    pixels <= 1_000_000 -> R.string.yurn_resolution_load_low
                    pixels <= 2_100_000 -> R.string.yurn_resolution_load_balanced
                    else -> R.string.yurn_resolution_load_high
                }
                Text(
                    uiStr(R.string.yurn_resolution_megapixels, pixels / 1_000_000.0),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Text(
                    uiStr(R.string.yurn_resolution_render_load, uiStr(load)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            } else {
                Text(uiStr(R.string.yurn_resolution_preview_empty), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun aspectLabels() = listOf(
    Aspect.DISPLAY to uiStr(R.string.yurn_display_aspect),
    Aspect.WIDE to "16:9",
    Aspect.CLASSIC to "4:3",
    Aspect.CUSTOM to uiStr(R.string.yurn_resolution_manual)
)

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
private fun AspectOptions(
    selected: Aspect,
    displayAspect: Double,
    modifier: Modifier,
    verticalScroll: ScrollState? = null,
    verticalPreviewHeight: Dp = 40.dp,
    onSelect: (Aspect) -> Unit
) {
    val options = aspectLabels()
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        if (verticalScroll != null) {
            BoxWithConstraints(Modifier.fillMaxHeight().padding(3.dp)) {
                Column(
                    Modifier.fillMaxWidth().selectableGroup().verticalScroll(verticalScroll).heightIn(min = maxHeight),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    for ((option, label) in options) {
                        AspectTile(label, option.previewRatio(displayAspect), displayAspect, selected == option,
                            Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            previewHeight = verticalPreviewHeight, minimumHeight = maxOf(48.dp, verticalPreviewHeight + 6.dp)
                        ) { onSelect(option) }
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup().padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for ((option, label) in options) {
                    AspectTile(label, option.previewRatio(displayAspect), displayAspect, selected == option,
                        Modifier.weight(1f).fillMaxHeight(), previewHeight = 82.dp, minimumHeight = 66.dp
                    ) { onSelect(option) }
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
private fun PresetTile(
    height: Int, selected: Boolean, modifier: Modifier, dimensions: String? = null, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.secondaryContainer else colors.surface,
        border = colors.selectionTileBorder(selected)
    ) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${height}p", style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                if (dimensions != null) {
                    Text(dimensions, style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AspectTile(
    label: String,
    ratio: Double?,
    displayAspect: Double,
    selected: Boolean,
    modifier: Modifier,
    previewHeight: Dp,
    minimumHeight: Dp,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(
        selected = selected, onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent
    ) {
        PhoneAspectPreview(label, ratio, displayAspect, foreground, previewHeight, minimumHeight, selected)
    }
}

@Composable
private fun PhoneAspectPreview(
    label: String,
    ratio: Double?,
    displayAspect: Double,
    foreground: Color,
    previewHeight: Dp,
    minimumHeight: Dp,
    selected: Boolean
) {
    val phoneRatio = displayAspect.coerceAtLeast(1.0).toFloat()
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, label = "aspect preview")
    Box(
        Modifier.fillMaxWidth().heightIn(min = minimumHeight).padding(horizontal = 3.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.width(previewHeight * phoneRatio).aspectRatio(phoneRatio)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = if (selected) 2.dp.toPx() else 1.5.dp.toPx()
                if (size.width < 8 * stroke || size.height < 6 * stroke) return@Canvas
                val radius = CornerRadius(6.dp.toPx())
                drawRoundRect(foreground, topLeft = Offset(stroke, stroke),
                    size = Size(size.width - 2 * stroke, size.height - 2 * stroke),
                    cornerRadius = radius, style = Stroke(stroke))

                val screenInset = 3.5.dp.toPx()
                val screenWidth = (size.width - 2 * screenInset).coerceAtLeast(0f)
                val screenHeight = (size.height - 2 * screenInset).coerceAtLeast(0f)
                val contentRatio = ratio?.toFloat()
                val activeWidth = contentRatio?.let { minOf(screenWidth, screenHeight * it) } ?: screenWidth
                val activeHeight = contentRatio?.let { minOf(screenHeight, screenWidth / it) } ?: screenHeight
                drawRoundRect(foreground.copy(alpha = 0.08f),
                    topLeft = Offset(screenInset, screenInset),
                    size = Size(screenWidth, screenHeight), cornerRadius = CornerRadius(4.dp.toPx()))
                drawRoundRect(foreground.copy(alpha = if (selected) 0.26f else 0.16f),
                    topLeft = Offset((size.width - activeWidth) / 2, (size.height - activeHeight) / 2),
                    size = Size(activeWidth, activeHeight), cornerRadius = CornerRadius(3.dp.toPx()))
            }
            Text(label, Modifier.padding(horizontal = 6.dp), color = foreground, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
