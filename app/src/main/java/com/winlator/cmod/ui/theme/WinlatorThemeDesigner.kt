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
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.material3.Text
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
        onClick = { expanded = true }, modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.size(11.dp))
            Column(Modifier.weight(1f)) {
                Text("Конструктор оформления", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text("${appearance.fontName} · ${appearance.cornerRadius} px", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (expanded) {
        MotionSheet(onDismissRequest = { expanded = false }, containerColor = MaterialTheme.colorScheme.background) { _ ->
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
    var shadowMenu by remember { mutableStateOf(false) }
    fun update(next: WinlatorAppearance) {
        appearance = next
        WinlatorThemeManager.setAppearance(context, next)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importAppearanceFile(context, uri, "font")?.let { file -> update(appearance.copy(fontName = "Пользовательский", customFontPath = file.absolutePath)) }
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
                Box {
                    TextButton(onClick = { fontMenu = true }) { Text(appearance.fontName) }
                    DropdownMenu(expanded = fontMenu, onDismissRequest = { fontMenu = false }) {
                        listOf("Arial", "Times New Roman", "Courier New", "Cursive").forEach { font ->
                            DropdownMenuItem(text = { Text(font) }, onClick = {
                                fontMenu = false
                                update(appearance.copy(fontName = font, customFontPath = ""))
                            })
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) }) { Text("Загрузить свой") }
            }
            Text("Выбор системного шрифта либо файла TTF/OTF.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        DesignerSection("Стиль и цвет текста") {
            Column {
                StyleCheck("Жирный", appearance.bold) { update(appearance.copy(bold = it)) }
                StyleCheck("Курсив", appearance.italic) { update(appearance.copy(italic = it)) }
                StyleCheck("Подчёркнутый", appearance.underline) { update(appearance.copy(underline = it)) }
            }
            ColorSettingRow("Заливка", appearance.fontColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.onSurface.toArgb(), onColor = { colorTarget = "font" })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickColor("Чёрный", Color.Black) { update(appearance.copy(fontColor = android.graphics.Color.BLACK)) }
                QuickColor("Белый", Color.White) { update(appearance.copy(fontColor = android.graphics.Color.WHITE)) }
                TextButton(onClick = { update(appearance.copy(fontColor = 0)) }) { Text("По теме") }
            }
            EffectSettingRow("Обводка", appearance.outlineEnabled, appearance.outlineColor, { update(appearance.copy(outlineEnabled = it)) }, { colorTarget = "outline" })
            EffectSettingRow("Тень", appearance.shadowEnabled, appearance.shadowColor, { update(appearance.copy(shadowEnabled = it)) }, { colorTarget = "shadow" })
            if (appearance.shadowEnabled) {
                Box {
                    TextButton(onClick = { shadowMenu = true }) { Text("Сторона тени: ${appearance.shadowSide}") }
                    DropdownMenu(expanded = shadowMenu, onDismissRequest = { shadowMenu = false }) {
                        listOf("Верхняя", "Нижняя", "Слева", "Справа").forEach { side ->
                            DropdownMenuItem(text = { Text(side) }, onClick = { shadowMenu = false; update(appearance.copy(shadowSide = side)) })
                        }
                    }
                }
            }
        }

        DesignerSection("Фон и блоки") {
            ColorSettingRow("Цвет фона", appearance.backgroundColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb(), onColor = { colorTarget = "background" })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (appearance.backgroundImagePath.isNotEmpty()) File(appearance.backgroundImagePath).name else "Изображение не выбрано", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Загрузить") }
                if (appearance.backgroundImagePath.isNotEmpty()) TextButton(onClick = { update(appearance.copy(backgroundImagePath = "")) }) { Text("Сбросить") }
            }
            ColorSettingRow("Цвет блока", appearance.blockColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.surface.toArgb(), onColor = { colorTarget = "block" })
            Text("Скругление блоков: ${appearance.cornerRadius} px", style = MaterialTheme.typography.bodyMedium)
            Slider(value = appearance.cornerRadius.toFloat(), onValueChange = { update(appearance.copy(cornerRadius = it.roundToInt().coerceIn(0, 30))) }, valueRange = 0f..30f, steps = 29)
        }
        TextButton(onClick = { update(WinlatorAppearance()) }, modifier = Modifier.align(Alignment.End)) { Text("Сбросить оформление") }
    }
    colorTarget?.let { target ->
        val selected = when (target) {
            "font" -> appearance.fontColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.onSurface.toArgb()
            "outline" -> appearance.outlineColor
            "shadow" -> appearance.shadowColor
            "background" -> appearance.backgroundColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.background.toArgb()
            else -> appearance.blockColor.takeIf { it != 0 } ?: MaterialTheme.colorScheme.surface.toArgb()
        }
        ColorWheelDialog(title = when (target) { "font" -> "Заливка текста"; "outline" -> "Цвет обводки"; "shadow" -> "Цвет тени"; "background" -> "Цвет фона"; else -> "Цвет блока" }, initial = selected,
            onDismiss = { colorTarget = null }, onPick = { color ->
                when (target) {
                    "font" -> update(appearance.copy(fontColor = color))
                    "outline" -> update(appearance.copy(outlineColor = color))
                    "shadow" -> update(appearance.copy(shadowColor = color))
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
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(radius),
        color = appearance.blockColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.surface,
        border = if (appearance.outlineEnabled) androidx.compose.foundation.BorderStroke(1.dp, Color(appearance.outlineColor)) else null,
        shadowElevation = if (appearance.shadowEnabled) 8.dp else 0.dp, tonalElevation = 0.dp
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Предпросмотр", style = MaterialTheme.typography.titleSmall, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
            Text("YurNLator · ${appearance.fontName} · AaBb 0123", style = MaterialTheme.typography.bodyMedium, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun DesignerSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        content()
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        ColorDot(color, onColor)
        RainbowSwatch(Modifier.size(24.dp).clickable(onClick = onColor))
    }
}

@Composable
private fun EffectSettingRow(label: String, enabled: Boolean, color: Int, onToggle: (Boolean) -> Unit, onColor: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = enabled, onCheckedChange = onToggle)
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
    context.contentResolver.openInputStream(uri).use { input -> requireNotNull(input).use { source -> destination.outputStream().use(source::copyTo) } }
    destination
}.getOrNull()
