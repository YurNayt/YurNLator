package com.winlator.cmod.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.components.SelectionFilterChip
import com.winlator.cmod.ui.theme.ThemedText as Text

internal data class FontOption(val name: String, val path: String = "")

private val presets = listOf("Arial", "Times New Roman", "Courier New", "Cursive").map { FontOption(it) }

@Composable
internal fun FontPickerRow(
    current: FontOption,
    imported: List<FontOption>,
    onSelect: (FontOption) -> Unit,
    onUpload: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            ThemedOutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), shape = defaultActionShape, contentPadding = padding) {
                Text(current.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(20.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (presets + imported).forEachIndexed { index, font ->
                    if (index == presets.size) HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(font.name, fontWeight = if (font == current) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { open = false; onSelect(font) }
                    )
                }
            }
        }
        UploadButton("Загрузить свой", onUpload, Modifier.fillMaxWidth(.56f))
    }
}

@Composable
internal fun UploadButton(label: String, onUpload: () -> Unit, modifier: Modifier = Modifier) {
    ThemedOutlinedButton(onClick = onUpload, shape = defaultActionShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), modifier = modifier) {
        Icon(Icons.Outlined.FileUpload, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun FontStyleButtons(a: WinlatorAppearance, update: (WinlatorAppearance) -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.appearanceSurfaceEffect(shape), shape = shape,
        color = scheme.surface, border = appearanceBorder(BorderStroke(1.dp, scheme.outline))
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            listOf("Жирный", "Курсив").forEachIndexed { i, label ->
                val selected = if (i == 0) a.bold else a.italic
                if (i == 1) VerticalDivider(color = scheme.outlineVariant)
                Box(
                    Modifier.width(48.dp).heightIn(min = 40.dp)
                        .background(if (selected) scheme.secondaryContainer else Color.Transparent)
                        .semantics { contentDescription = label }
                        .toggleable(value = selected, role = Role.Checkbox) {
                            update(if (i == 0) a.copy(bold = it) else a.copy(italic = it))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (i == 0) "Ж" else "К", style = MaterialTheme.typography.titleMedium,
                        color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                        fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (i == 1) FontStyle.Italic else FontStyle.Normal)
                }
            }
        }
    }
}

@Composable
internal fun FontAssignment(label: String, second: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        listOf("Первый", "Второй").forEachIndexed { index, name ->
            SelectionFilterChip(selected = second == (index == 1), onClick = { change(index == 1) },
                shape = MaterialTheme.shapes.medium, useAppearanceEffects = true, label = { Text(name) })
        }
    }
}

@Composable
internal fun DesignerSwitch(label: String, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = enabled, onCheckedChange = null)
    }
}

/** A zero value follows the theme. The colour wheel always returns opaque ARGB. */
@Composable
internal fun DesignerColors(
    title: String,
    value: Int,
    themeColor: Color? = null,
    gray: Boolean = true,
    showTitle: Boolean = true,
    onPick: (Int) -> Unit
) {
    var wheel by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val options = buildList {
        if (themeColor != null) add("По теме" to 0)
        add("Чёрный" to android.graphics.Color.BLACK)
        add("Белый" to android.graphics.Color.WHITE)
        if (gray) add("Серый" to 0xFF808080.toInt())
    }
    val custom = options.none { it.second == value }
    if (showTitle) Text(title, style = MaterialTheme.typography.bodyLarge)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (name, argb) ->
            SelectionFilterChip(
                selected = value == argb, onClick = { onPick(argb) },
                shape = MaterialTheme.shapes.medium, useAppearanceEffects = true,
                label = { Text(name, maxLines = 1) },
                leadingIcon = {
                    if (argb == 0) Icon(Icons.Outlined.Palette, null, Modifier.size(16.dp))
                    else Box(Modifier.size(16.dp).background(Color(argb), CircleShape)
                        .border(1.dp, colors.outline.copy(alpha = .5f), CircleShape))
                }
            )
        }
        SelectionFilterChip(
            selected = custom, onClick = { wheel = true },
            shape = MaterialTheme.shapes.medium, useAppearanceEffects = true,
            label = { Text("Свой цвет", maxLines = 1) },
            leadingIcon = {
                if (custom) Box(Modifier.size(16.dp).background(Color(value), CircleShape)
                    .border(1.dp, colors.outline.copy(alpha = .5f), CircleShape))
                else RainbowSwatch(Modifier.size(16.dp))
            }
        )
    }
    if (wheel) ColorWheelDialog(title, if (value == 0) themeColor?.toArgb() ?: value else value,
        onDismiss = { wheel = false }, onPick = { wheel = false; onPick(it) })
}
