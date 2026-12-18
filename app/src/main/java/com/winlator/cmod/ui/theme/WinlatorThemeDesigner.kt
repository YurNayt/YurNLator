package com.winlator.cmod.ui.theme

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.ui.components.MotionSheet
import java.io.File
import kotlin.math.roundToInt

@Composable
fun WinlatorThemeDesignerCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appearance = WinlatorThemeManager.appearance(context)
    var expanded by remember { mutableStateOf(false) }
    Surface(
        onClick = { expanded = true }, modifier = modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = appearanceBorder(androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)),
        tonalElevation = 0.dp
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.size(11.dp))
            Column(Modifier.weight(1f)) {
                Text("Конструктор оформления", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val scheme = MaterialTheme.colorScheme
                    for (color in listOf(scheme.primary, scheme.surfaceVariant, scheme.onSurface)) {
                        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(50)))
                    }
                    Text("${appearance.fontName} · ${appearance.cornerRadius} dp", style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant)
                }
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (expanded) {
        MotionSheet(onDismissRequest = { expanded = false }) { _ ->
            ThemeDesignerSheet()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeDesignerSheet() {
    val context = LocalContext.current
    var appearance by remember { mutableStateOf(WinlatorThemeManager.appearance(context)) }
    var colorTarget by remember { mutableStateOf<String?>(null) }
    var fontMenu by remember { mutableStateOf(false) }
    fun update(next: WinlatorAppearance) {
        appearance = next
        WinlatorThemeManager.setAppearance(context, next)
    }
    val fontNames = remember(context) { context.getSharedPreferences("appearance_fonts", Context.MODE_PRIVATE) }
    val fonts = remember(context, appearance.customFontPath) {
        File(context.filesDir, "appearance").listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("font_") && it.length() > 0 }
            .sortedBy { it.name }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importAppearanceFile(context, uri, "font")?.let { file ->
            val column = android.provider.OpenableColumns.DISPLAY_NAME
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            fontNames.edit().putString(file.name, name).apply()
            update(appearance.copy(fontName = name, customFontPath = file.absolutePath))
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importAppearanceFile(context, uri, "background")?.let { file -> update(appearance.copy(backgroundImagePath = file.absolutePath)) }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Оформление", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text("Настройте вид интерфейса эмулятора. Изменения применяются сразу.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        ThemePreviewCard(appearance)

        DesignerSection("Шрифт") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { fontMenu = true }) {
                        Text(appearance.fontName, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = fontMenu, onDismissRequest = { fontMenu = false }) {
                        listOf("Arial", "Times New Roman", "Courier New", "Cursive").forEach { font ->
                            DropdownMenuItem(text = { Text(font) }, onClick = {
                                fontMenu = false
                                update(appearance.copy(fontName = font, customFontPath = ""))
                            })
                        }
                        if (fonts.isNotEmpty()) HorizontalDivider()
                        fonts.forEachIndexed { index, file ->
                            val name = fontNames.getString(file.name, null) ?: "Пользовательский ${index + 1}"
                            DropdownMenuItem(text = { Text(name) }, onClick = {
                                fontMenu = false
                                update(appearance.copy(fontName = name, customFontPath = file.absolutePath))
                            })
                        }
                    }
                }
                TextButton(onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) }) { Text("Загрузить свой") }
            }
            Text("Системные варианты содержат кириллицу и латиницу. Для TTF/OTF нужны оба набора символов.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        DesignerSection("Стиль и цвет текста") {
            Column {
                StyleCheck("Жирный", appearance.bold) { update(appearance.copy(bold = it)) }
                StyleCheck("Курсив", appearance.italic) { update(appearance.copy(italic = it)) }
            }
            ColorSettingRow("Заливка", appearance.fontColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.onSurface.toArgb(), onColor = { colorTarget = "font" })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickColor("Чёрный", Color.Black) { update(appearance.copy(fontColor = android.graphics.Color.BLACK)) }
                QuickColor("Белый", Color.White) { update(appearance.copy(fontColor = android.graphics.Color.WHITE)) }
                TextButton(onClick = { update(appearance.copy(fontColor = 0)) }) { Text("По теме") }
            }
            EffectSettingRow("Обводка текста", appearance.textOutlineEnabled, appearance.textOutlineColor, { update(appearance.copy(textOutlineEnabled = it)) }, { colorTarget = "textOutline" })
            if (appearance.textOutlineEnabled) {
                Text("Толщина обводки текста: ${appearance.textOutlineWidth * 0.5f} dp")
                Slider(value = appearance.textOutlineWidth.toFloat(), onValueChange = { update(appearance.copy(textOutlineWidth = it.roundToInt())) }, valueRange = 1f..3f, steps = 1)
            }
        }

        DesignerSection("Контур и тень блоков") {
            EffectSettingRow("Обводка блоков", appearance.outlineEnabled, if (appearance.outlineCustomColor) appearance.outlineColor else MaterialTheme.colorScheme.outlineVariant.toArgb(), { update(appearance.copy(outlineEnabled = it)) }, { colorTarget = "outline" })
            if (appearance.outlineEnabled) {
                TextButton(onClick = { update(appearance.copy(outlineCustomColor = false)) }) { Text("Цвет по теме") }
                Text("Толщина обводки: ${appearance.outlineWidth} dp", style = MaterialTheme.typography.bodyMedium)
                Slider(value = appearance.outlineWidth.toFloat(), onValueChange = { update(appearance.copy(outlineWidth = it.roundToInt().coerceIn(1, 8))) }, valueRange = 1f..8f, steps = 6)
            }
            EffectSettingRow("Тень блоков", appearance.blockShadowEnabled, appearance.blockShadowColor, { update(appearance.copy(blockShadowEnabled = it)) }, { colorTarget = "blockShadow" })
            if (appearance.blockShadowEnabled) {
                OpacityControl("Интенсивность тени блоков", appearance.blockShadowIntensity) {
                    update(appearance.copy(blockShadowIntensity = it))
                }
            }
        }

        DesignerSection("Кнопки действий") {
            StyleCheck("Своё оформление кнопок", appearance.customButtons) { update(appearance.copy(customButtons = it)) }
            Text("Установить, редактировать, скачать и другие действия", style = MaterialTheme.typography.bodySmall)
            if (appearance.customButtons) {
                Text("Скругление кнопок: ${appearance.buttonRadius} dp")
                Slider(value = appearance.buttonRadius.toFloat(),
                    onValueChange = { update(appearance.copy(buttonRadius = it.roundToInt())) },
                    valueRange = 0f..30f, steps = 29)
                EffectSettingRow("Обводка кнопок", appearance.buttonOutlineEnabled,
                    if (appearance.buttonOutlineCustomColor) appearance.buttonOutlineColor else MaterialTheme.colorScheme.outline.toArgb(),
                    { update(appearance.copy(buttonOutlineEnabled = it)) }, { colorTarget = "buttonOutline" })
                if (appearance.buttonOutlineEnabled) {
                    TextButton(onClick = { update(appearance.copy(buttonOutlineCustomColor = false)) }) { Text("Цвет по теме") }
                    Text("Толщина обводки: ${appearance.buttonOutlineWidth} dp")
                    Slider(value = appearance.buttonOutlineWidth.toFloat(),
                        onValueChange = { update(appearance.copy(buttonOutlineWidth = it.roundToInt())) },
                        valueRange = 1f..8f, steps = 6)
                }
                EffectSettingRow("Тень кнопок", appearance.buttonShadowEnabled, appearance.buttonShadowColor,
                    { update(appearance.copy(buttonShadowEnabled = it)) }, { colorTarget = "buttonShadow" })
                if (appearance.buttonShadowEnabled) {
                    OpacityControl("Интенсивность тени кнопок", appearance.buttonShadowIntensity) {
                        update(appearance.copy(buttonShadowIntensity = it))
                    }
                }
                ThemedButton(onClick = { colorTarget = "buttonOutline" }, modifier = Modifier.fillMaxWidth()) {
                    Text("Выбрать цвет обводки")
                }
            }
        }

        DesignerSection("Панель навигации") {
            ColorSettingRow("Заливка панели", appearance.panelColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb(), onColor = { colorTarget = "panel" })
            TextButton(onClick = { update(appearance.copy(panelColor = 0)) }) { Text("Заливка по теме") }
            OpacityControl("Непрозрачность панели", appearance.panelOpacity) { update(appearance.copy(panelOpacity = it)) }
            Text("Скругление панели: ${appearance.panelRadius} dp")
            Slider(value = appearance.panelRadius.toFloat(), onValueChange = { update(appearance.copy(panelRadius = it.roundToInt())) }, valueRange = 0f..30f, steps = 29)
            EffectSettingRow("Обводка панели", appearance.panelOutlineEnabled, if (appearance.panelOutlineCustomColor) appearance.panelOutlineColor else MaterialTheme.colorScheme.outlineVariant.toArgb(), { update(appearance.copy(panelOutlineEnabled = it)) }, { colorTarget = "panelOutline" })
            if (appearance.panelOutlineEnabled) {
                TextButton(onClick = { update(appearance.copy(panelOutlineCustomColor = false)) }) { Text("Обводка по теме") }
                Text("Толщина обводки панели: ${appearance.panelOutlineWidth} dp")
                Slider(value = appearance.panelOutlineWidth.toFloat(), onValueChange = { update(appearance.copy(panelOutlineWidth = it.roundToInt())) }, valueRange = 1f..8f, steps = 6)
            }
            EffectSettingRow("Тень панели", appearance.panelShadowEnabled, appearance.panelShadowColor, { update(appearance.copy(panelShadowEnabled = it)) }, { colorTarget = "panelShadow" })
            if (appearance.panelShadowEnabled) {
                OpacityControl("Интенсивность тени панели", appearance.panelShadowIntensity) { update(appearance.copy(panelShadowIntensity = it)) }
            }
        }

        DesignerSection("Фон и блоки") {
            ColorSettingRow("Цвет фона", appearance.backgroundColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb(), onColor = { colorTarget = "background" })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (appearance.backgroundImagePath.isNotEmpty()) File(appearance.backgroundImagePath).name else "Изображение не выбрано", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Загрузить") }
                if (appearance.backgroundImagePath.isNotEmpty()) TextButton(onClick = { update(appearance.copy(backgroundImagePath = "")) }) { Text("Сбросить") }
            }
            if (appearance.backgroundImagePath.isNotEmpty()) OpacityControl("Непрозрачность изображения", appearance.backgroundImageOpacity) { update(appearance.copy(backgroundImageOpacity = it)) }
            ColorSettingRow("Цвет блока", appearance.blockColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.surface.toArgb(), onColor = { colorTarget = "block" })
            OpacityControl("Прозрачность блоков", appearance.blockOpacity) { update(appearance.copy(blockOpacity = it)) }
            Text("Скругление блоков: ${appearance.cornerRadius} dp", style = MaterialTheme.typography.bodyMedium)
            Slider(value = appearance.cornerRadius.toFloat(), onValueChange = { update(appearance.copy(cornerRadius = it.roundToInt().coerceIn(0, 30))) }, valueRange = 0f..30f, steps = 29)
        }
        TextButton(onClick = { update(WinlatorAppearance()) }, modifier = Modifier.align(Alignment.End)) { Text("Сбросить оформление") }
    }
    colorTarget?.let { target ->
        val selected = when (target) {
            "font" -> appearance.fontColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.onSurface.toArgb()
            "outline" -> if (appearance.outlineCustomColor) appearance.outlineColor else MaterialTheme.colorScheme.outlineVariant.toArgb()
            "textOutline" -> appearance.textOutlineColor
            "blockShadow" -> appearance.blockShadowColor
            "panel" -> appearance.panelColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb()
            "panelOutline" -> if (appearance.panelOutlineCustomColor) appearance.panelOutlineColor else MaterialTheme.colorScheme.outlineVariant.toArgb()
            "buttonOutline" -> if (appearance.buttonOutlineCustomColor) appearance.buttonOutlineColor else MaterialTheme.colorScheme.outline.toArgb()
            "buttonShadow" -> appearance.buttonShadowColor
            "panelShadow" -> appearance.panelShadowColor
            "background" -> appearance.backgroundColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb()
            else -> appearance.blockColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.surface.toArgb()
        }
        val title = when (target) {
            "font" -> "Заливка текста"
            "outline" -> "Обводка блоков"
            "textOutline" -> "Обводка текста"
            "blockShadow" -> "Тень блоков"
            "panel" -> "Заливка панели"
            "panelOutline" -> "Обводка панели"
            "buttonOutline" -> "Обводка кнопок"
            "buttonShadow" -> "Тень кнопок"
            "panelShadow" -> "Тень панели"
            "background" -> "Цвет фона"
            else -> "Цвет блока"
        }
        ColorWheelDialog(title = title, initial = selected,
            onDismiss = { colorTarget = null }, onPick = { color ->
                when (target) {
                    "font" -> update(appearance.copy(fontColor = color))
                    "outline" -> update(appearance.copy(outlineColor = color, outlineCustomColor = true))
                    "textOutline" -> update(appearance.copy(textOutlineColor = color))
                    "blockShadow" -> update(appearance.copy(blockShadowColor = color))
                    "panel" -> update(appearance.copy(panelColor = color))
                    "panelOutline" -> update(appearance.copy(panelOutlineColor = color, panelOutlineCustomColor = true))
                    "buttonOutline" -> update(appearance.copy(buttonOutlineColor = color, buttonOutlineCustomColor = true, buttonOutlineEnabled = true))
                    "buttonShadow" -> update(appearance.copy(buttonShadowColor = color))
                    "panelShadow" -> update(appearance.copy(panelShadowColor = color))
                    "background" -> update(appearance.copy(backgroundColor = color))
                    else -> update(appearance.copy(blockColor = color))
                }
                colorTarget = null
            })
    }
}

@Composable
private fun ThemePreviewCard(appearance: WinlatorAppearance) {
    val radius = appearance.cornerRadius.dp
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(RoundedCornerShape(radius)), shape = RoundedCornerShape(radius),
        color = (appearance.blockColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.surface.copy(alpha = 1f)).copy(alpha = appearance.blockOpacity / 100f),
        border = appearanceBorder(androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)),
        shadowElevation = 0.dp, tonalElevation = 0.dp
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Предпросмотр", style = MaterialTheme.typography.titleSmall, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
            Text("Русский / English · Жж Aa · 0123", style = MaterialTheme.typography.bodyMedium, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun OpacityControl(label: String, value: Int, onValue: (Int) -> Unit) {
    Column {
        Text("$label: $value%", style = MaterialTheme.typography.bodyMedium)
        Slider(value = value.toFloat(), onValueChange = { onValue(it.roundToInt().coerceIn(0, 100)) }, valueRange = 0f..100f, steps = 19)
    }
}

@Composable
private fun DesignerSection(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape),
        shape = shape, color = colors.surface,
        border = appearanceBorder(androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
            content()
        }
    }
}

@Composable
private fun StyleCheck(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onChecked)) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ColorSettingRow(label: String, color: Int, onColor: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        ColorDot(color, onColor)
        RainbowSwatch(Modifier.size(24.dp).clickable(onClick = onColor))
    }
}

@Composable
private fun EffectSettingRow(label: String, enabled: Boolean, color: Int, onToggle: (Boolean) -> Unit, onColor: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = enabled, onCheckedChange = onToggle)
        ColorDot(color, onColor)
        RainbowSwatch(Modifier.size(24.dp).clickable(onClick = onColor))
    }
}

@Composable
private fun QuickColor(label: String, color: Color, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 5.dp)) {
        Box(Modifier.size(20.dp).background(color, RoundedCornerShape(50)))
        Text(label, modifier = Modifier.padding(start = 5.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ColorDot(color: Int, onClick: () -> Unit) {
    Box(Modifier.size(26.dp).background(Color(color), RoundedCornerShape(50)).clickable(onClick = onClick))
}

private fun importAppearanceFile(context: Context, uri: Uri, kind: String): File? = runCatching {
    val ext = context.contentResolver.getType(uri)?.substringAfter('/')?.takeIf { it.matches(Regex("[A-Za-z0-9]+")) } ?: if (kind == "font") "ttf" else "img"
    val destination = File(File(context.filesDir, "appearance").apply { mkdirs() }, "${kind}_${System.currentTimeMillis()}.$ext")
    try {
        requireNotNull(context.contentResolver.openInputStream(uri)).use { source ->
            destination.outputStream().use(source::copyTo)
        }
        if (kind == "font") android.graphics.Typeface.createFromFile(destination)
        destination
    } catch (error: Exception) {
        destination.delete()
        throw error
    }
}.getOrNull()
