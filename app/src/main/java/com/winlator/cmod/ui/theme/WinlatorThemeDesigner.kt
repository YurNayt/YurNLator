package com.winlator.cmod.ui.theme

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.LocalView
import androidx.compose.material.icons.outlined.WebAsset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    var expanded by rememberSaveable { mutableStateOf(false) }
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

@Composable
private fun ThemeDesignerSheet() {
    val context = LocalContext.current
    var appearance by remember { mutableStateOf(WinlatorThemeManager.appearance(context)) }
    var importingSecond by rememberSaveable { mutableStateOf(false) }
    fun update(next: WinlatorAppearance) {
        appearance = next
        WinlatorThemeManager.setAppearance(context, next)
    }
    val fontNames = remember(context) { context.getSharedPreferences("appearance_fonts", Context.MODE_PRIVATE) }
    fun selectFont(second: Boolean, font: FontOption) {
        update(if (second) appearance.copy(secondFontName = font.name, secondFontPath = font.path)
            else appearance.copy(fontName = font.name, customFontPath = font.path))
    }
    val fonts = remember(context, appearance.customFontPath, appearance.secondFontPath) {
        File(context.filesDir, "appearance").listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("font_") && it.length() > 0 }
            .sortedBy { it.name }
            .mapIndexed { index, file ->
                FontOption(fontNames.getString(file.name, null) ?: "Пользовательский ${index + 1}", file.absolutePath)
            }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val file = importAppearanceFile(context, uri, "font")
            if (file == null) {
                android.widget.Toast.makeText(context, "Не удалось открыть шрифт TTF или OTF", android.widget.Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            val column = android.provider.OpenableColumns.DISPLAY_NAME
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            fontNames.edit().putString(file.name, name).apply()
            selectFont(importingSecond, FontOption(name, file.absolutePath))
        }
    }
    fun uploadFont(second: Boolean) {
        importingSecond = second
        fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype", "application/octet-stream"))
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importAppearanceFile(context, uri, "background")?.let { file ->
            update(appearance.copy(backgroundImagePath = file.absolutePath, wallpaperTurns = 0, wallpaperLocked = false))
        }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Настройте вид интерфейса эмулятора. Изменения применяются сразу.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ThemePreviewCard(appearance)

        DesignerSection("Шрифт и текст", Icons.Outlined.TextFields) {
            if (appearance.secondFontEnabled) Text("Первый шрифт · Кириллица", style = MaterialTheme.typography.labelLarge)
            FontPickerRow(FontOption(appearance.fontName, appearance.customFontPath), fonts,
                onSelect = { selectFont(false, it) }, onUpload = { uploadFont(false) })
            if (appearance.secondFontEnabled) {
                Text("Второй шрифт · Латиница", style = MaterialTheme.typography.labelLarge)
                FontPickerRow(FontOption(appearance.secondFontName, appearance.secondFontPath), fonts,
                    onSelect = { selectFont(true, it) }, onUpload = { uploadFont(true) })
            } else {
                Text("Системные варианты содержат кириллицу и латиницу.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                FontStyleButtons(appearance, ::update)
                DesignerSwitch("Второй шрифт", appearance.secondFontEnabled) {
                    update(appearance.copy(secondFontEnabled = it))
                }
            }
            if (appearance.secondFontEnabled) {
                FontAssignment("Цифры", appearance.secondFontDigits) { update(appearance.copy(secondFontDigits = it)) }
                FontAssignment("Символы", appearance.secondFontSymbols) { update(appearance.copy(secondFontSymbols = it)) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Размер шрифта: ${appearance.fontScalePercent}%", style = MaterialTheme.typography.bodyLarge)
            Slider(value = appearance.fontScalePercent.toFloat(), valueRange = 80f..140f, steps = 11,
                onValueChange = { update(appearance.copy(fontScalePercent = (it / 5f).roundToInt() * 5)) })
            DesignerColors("Цвет текста", appearance.fontColor, MaterialTheme.colorScheme.onSurface, gray = false) {
                update(appearance.copy(fontColor = it))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DesignerSwitch("Обводка текста", appearance.textOutlineEnabled) {
                update(appearance.copy(textOutlineEnabled = it))
            }
            if (appearance.textOutlineEnabled) {
                DesignerColors("Обводка текста", appearance.textOutlineColor, MaterialTheme.colorScheme.background,
                    showTitle = false) { update(appearance.copy(textOutlineColor = it)) }
                Text("Толщина обводки текста: ${appearance.textOutlineWidth * 0.5f} dp")
                Slider(value = appearance.textOutlineWidth.toFloat(), onValueChange = { update(appearance.copy(textOutlineWidth = it.roundToInt())) }, valueRange = 1f..3f, steps = 1)
            }
        }

        DesignerSection("Фон", Icons.Outlined.Wallpaper) {
            DesignerColors("Цвет фона", appearance.backgroundColor, MaterialTheme.colorScheme.background) {
                update(appearance.copy(backgroundColor = it))
            }
            val hasImage = appearance.backgroundImagePath.isNotEmpty()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (hasImage) File(appearance.backgroundImagePath).name else "Изображение не выбрано",
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (hasImage) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                UploadButton("Загрузить", { imagePicker.launch(arrayOf("image/*")) })
            }
            if (hasImage) {
                val view = LocalView.current
                val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                    ThemedOutlinedButton(
                        onClick = { update(appearance.copy(wallpaperTurns = (appearance.wallpaperTurns + 1) % 4)) },
                        shape = defaultActionShape, contentPadding = padding
                    ) {
                        Icon(Icons.Outlined.RotateRight, "Повернуть по часовой стрелке", Modifier.size(20.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("90°")
                    }
                    ThemedOutlinedButton(
                        onClick = { update(appearance.copy(backgroundImagePath = "", wallpaperTurns = 0, wallpaperLocked = false)) },
                        modifier = Modifier.weight(1f, fill = false), shape = defaultActionShape, contentPadding = padding
                    ) { Text("Сбросить изображение") }
                }
                DesignerSwitch("Сохранять ориентацию изображения", appearance.wallpaperLocked) { locked ->
                    val display = view.display?.rotation ?: 0
                    val visible = WallpaperOrientation.visibleTurns(appearance.wallpaperTurns, appearance.wallpaperLocked, display)
                    update(appearance.copy(wallpaperLocked = locked,
                        wallpaperTurns = WallpaperOrientation.storeTurns(visible, locked, display)))
                }
                OpacityControl("Непрозрачность изображения", appearance.backgroundImageOpacity) {
                    update(appearance.copy(backgroundImageOpacity = it))
                }
            }
        }

        DesignerSection("Контур и тень блоков", Icons.Outlined.Layers) {
            DesignerColors("Цвет блока", appearance.blockColor, MaterialTheme.colorScheme.surface) {
                update(appearance.copy(blockColor = it))
            }
            OpacityControl("Непрозрачность блоков", appearance.blockOpacity) { update(appearance.copy(blockOpacity = it)) }
            RadiusControl("Скругление блоков", appearance.cornerRadius) { update(appearance.copy(cornerRadius = it)) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DesignerOutline("Обводка блоков", appearance.outlineEnabled, appearance.outlineWidth,
                if (appearance.outlineCustomColor) appearance.outlineColor else 0,
                onToggle = { update(appearance.copy(outlineEnabled = it)) },
                onWidth = { update(appearance.copy(outlineWidth = it)) },
                onColor = { update(appearance.copy(outlineCustomColor = it != 0, outlineColor = it)) })
            DesignerShadow("Тень блоков", appearance.blockShadowEnabled, appearance.blockShadowColor,
                appearance.blockShadowIntensity,
                onToggle = { update(appearance.copy(blockShadowEnabled = it)) },
                onColor = { update(appearance.copy(blockShadowColor = it)) },
                onIntensity = { update(appearance.copy(blockShadowIntensity = it)) })
        }

        DesignerSection("Кнопки действий", Icons.Outlined.TouchApp) {
            DesignerSwitch("Своё оформление кнопок", appearance.customButtons) { update(appearance.copy(customButtons = it)) }
            Text("Установить, редактировать, скачать и другие действия", style = MaterialTheme.typography.bodySmall)
            if (appearance.customButtons) {
                RadiusControl("Скругление кнопок", appearance.buttonRadius) { update(appearance.copy(buttonRadius = it)) }
                DesignerOutline("Обводка кнопок", appearance.buttonOutlineEnabled, appearance.buttonOutlineWidth,
                    if (appearance.buttonOutlineCustomColor) appearance.buttonOutlineColor else 0,
                    themeColor = MaterialTheme.colorScheme.outline,
                    onToggle = { update(appearance.copy(buttonOutlineEnabled = it)) },
                    onWidth = { update(appearance.copy(buttonOutlineWidth = it)) },
                    onColor = { update(appearance.copy(buttonOutlineCustomColor = it != 0, buttonOutlineColor = it)) })
                DesignerShadow("Тень кнопок", appearance.buttonShadowEnabled, appearance.buttonShadowColor,
                    appearance.buttonShadowIntensity,
                    onToggle = { update(appearance.copy(buttonShadowEnabled = it)) },
                    onColor = { update(appearance.copy(buttonShadowColor = it)) },
                    onIntensity = { update(appearance.copy(buttonShadowIntensity = it)) })
                var pickBorder by remember { mutableStateOf(false) }
                ThemedButton(onClick = { pickBorder = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Выбрать цвет обводки")
                }
                if (pickBorder) {
                    val initial = if (appearance.buttonOutlineCustomColor) appearance.buttonOutlineColor
                        else MaterialTheme.colorScheme.outline.toArgb()
                    ColorWheelDialog("Обводка кнопок", initial, onDismiss = { pickBorder = false }) {
                        pickBorder = false
                        update(appearance.copy(buttonOutlineEnabled = true, buttonOutlineCustomColor = true, buttonOutlineColor = it))
                    }
                }
            }
        }

        DesignerSection("Панель навигации", Icons.Outlined.Dashboard) {
            DesignerColors("Заливка панели", appearance.panelColor, MaterialTheme.colorScheme.background) {
                update(appearance.copy(panelColor = it))
            }
            OpacityControl("Непрозрачность панели", appearance.panelOpacity) { update(appearance.copy(panelOpacity = it)) }
            RadiusControl("Скругление панели", appearance.panelRadius) { update(appearance.copy(panelRadius = it)) }
            DesignerOutline("Обводка панели", appearance.panelOutlineEnabled, appearance.panelOutlineWidth,
                if (appearance.panelOutlineCustomColor) appearance.panelOutlineColor else 0,
                onToggle = { update(appearance.copy(panelOutlineEnabled = it)) },
                onWidth = { update(appearance.copy(panelOutlineWidth = it)) },
                onColor = { update(appearance.copy(panelOutlineCustomColor = it != 0, panelOutlineColor = it)) })
            DesignerShadow("Тень панели", appearance.panelShadowEnabled, appearance.panelShadowColor,
                appearance.panelShadowIntensity,
                onToggle = { update(appearance.copy(panelShadowEnabled = it)) },
                onColor = { update(appearance.copy(panelShadowColor = it)) },
                onIntensity = { update(appearance.copy(panelShadowIntensity = it)) })
        }

        DesignerSection("Окна", Icons.Outlined.WebAsset) {
            DesignerColors("Цвет заливки", appearance.windowColor, MaterialTheme.colorScheme.surface) {
                update(appearance.copy(windowColor = it))
            }
            OpacityControl("Прозрачность заливки", appearance.windowTransparency) {
                update(appearance.copy(windowTransparency = it))
            }
            Text("При 0% видна только заливка. При 100% фоновое изображение видно так же, как на основном экране.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            RadiusControl("Скругление окон", appearance.windowRadius) { update(appearance.copy(windowRadius = it)) }
        }

        TextButton(onClick = { update(WinlatorAppearance()) }, modifier = Modifier.align(Alignment.End)) { Text("Сбросить оформление") }
    }
}

@Composable
private fun ThemePreviewCard(appearance: WinlatorAppearance) {
    val shape = appearanceShape(appearance.cornerRadius.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape), shape = shape,
        color = (appearance.blockColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 1f)).copy(alpha = appearance.blockOpacity / 100f),
        border = appearanceBorder(androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)),
        shadowElevation = 0.dp, tonalElevation = 0.dp
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Предпросмотр", style = MaterialTheme.typography.titleSmall, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
            Text("Русский / English · Жж Aa · 0123 !?", style = MaterialTheme.typography.bodyMedium, color = appearance.fontColor.takeIf { it != 0 }?.let(::Color) ?: MaterialTheme.colorScheme.onSurface)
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
private fun DesignerSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape),
        shape = shape, color = colors.surface,
        border = appearanceBorder(androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun RadiusControl(label: String, radius: Int, onValue: (Int) -> Unit) {
    Text("$label: $radius dp", style = MaterialTheme.typography.bodyMedium)
    Slider(value = radius.toFloat(), onValueChange = { onValue(it.roundToInt()) }, valueRange = 0f..30f, steps = 29)
}

@Composable
private fun DesignerOutline(
    title: String, enabled: Boolean, width: Int, color: Int,
    themeColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onToggle: (Boolean) -> Unit, onWidth: (Int) -> Unit, onColor: (Int) -> Unit
) {
    DesignerSwitch(title, enabled, onToggle)
    if (enabled) {
        DesignerColors(title, color, themeColor, showTitle = false, onPick = onColor)
        Text("Толщина обводки: $width dp", style = MaterialTheme.typography.bodyMedium)
        Slider(value = width.toFloat(), onValueChange = { onWidth(it.roundToInt()) }, valueRange = 1f..8f, steps = 6)
    }
}

@Composable
private fun DesignerShadow(
    title: String, enabled: Boolean, color: Int, intensity: Int,
    onToggle: (Boolean) -> Unit, onColor: (Int) -> Unit, onIntensity: (Int) -> Unit
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    DesignerSwitch(title, enabled, onToggle)
    if (enabled) {
        DesignerColors(title, color, showTitle = false, onPick = onColor)
        OpacityControl("Интенсивность тени", intensity, onIntensity)
    }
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
