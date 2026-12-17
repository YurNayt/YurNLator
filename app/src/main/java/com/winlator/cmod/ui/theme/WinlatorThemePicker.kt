package com.winlator.cmod.ui.theme

import com.winlator.cmod.ui.components.MotionSheet

import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.selectionTileBorder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun WinlatorThemeChoices(
    selected: WinlatorThemeType,
    onSelected: (WinlatorThemeType) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        WinlatorThemeType.values().forEach { theme ->
            ThemeChoiceRow(
                theme = theme,
                selected = theme == selected,
                onClick = { onSelected(theme) }
            )
        }
    }
}

@Composable
private fun ThemeChoiceRow(
    theme: WinlatorThemeType,
    selected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val appearance = WinlatorThemeManager.appearance(context)
    val preview = themeBadge(theme)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (appearance.outlineEnabled) BorderStroke(appearance.outlineWidth.dp, Color(appearance.outlineColor)) else MaterialTheme.colorScheme.selectionTileBorder(selected),
        tonalElevation = 0.dp
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThemePreview(preview)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(L10nDict.t(theme.displayName), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    L10nDict.t(theme.description),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun ThemePreview(colors: ThemePreviewColors) {
    Surface(
        modifier = Modifier.size(48.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.background,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Box(Modifier.padding(8.dp)) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(18.dp)
                    .background(colors.surface, RoundedCornerShape(5.dp))
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(15.dp)
                    .background(colors.accent, CircleShape)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WinlatorThemePreferenceCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appearance = WinlatorThemeManager.appearance(context)
    val current = WinlatorThemeManager.currentTheme()
    var expanded by remember { mutableStateOf(false) }

    Surface(
        onClick = { expanded = true },
        modifier = modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (appearance.outlineEnabled) appearance.outlineWidth.dp else 1.dp, if (appearance.outlineEnabled) Color(appearance.outlineColor) else MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.l_lbl_theme), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(L10nDict.t(current.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        }
    }

    if (expanded) {
        MotionSheet(onDismissRequest = { expanded = false }, containerColor = MaterialTheme.colorScheme.surface.copy(alpha = appearance.windowOpacity.coerceIn(0, 100) / 100f)) { _ ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(uiStr(R.string.l_thm_appearance), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    uiStr(R.string.l_thm_choose_the_yurnlator_theme_changes_are),
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.size(12.dp))
                WinlatorThemeChoices(
                    selected = current,
                    onSelected = { WinlatorThemeManager.setTheme(context, it) }
                )
                Spacer(Modifier.size(16.dp))
                TintPalette(current)
                Spacer(Modifier.size(8.dp))
                AccentPalette(current)
            }
        }
    }
}

/**
 * The tile next to a theme's name: not the theme's exact colours (the dark ones are all near-black
 * and looked alike, worst on the white theme) but a clear colour for each, so they tell apart at a
 * glance: white, charcoal, pure black, and a strong blue / red / purple / green.
 */
private fun themeBadge(theme: WinlatorThemeType): ThemePreviewColors = when (theme) {
    WinlatorThemeType.WHITE -> ThemePreviewColors(Color(0xFFFFFFFF), Color(0xFFE3E5EA), Color(0xFF25272D), Color(0xFFB9BBC2))
    WinlatorThemeType.BLACK -> ThemePreviewColors(Color(0xFF24262C), Color(0xFF3A3D45), Color(0xFFF2F2F4), Color(0xFF4A4D57))
    WinlatorThemeType.AMOLED -> ThemePreviewColors(Color(0xFF000000), Color(0xFF1C1C1C), Color(0xFFFFFFFF), Color(0xFF3A3A3A))
    WinlatorThemeType.BLUE -> ThemePreviewColors(Color(0xFF153F86), Color(0xFF2B5CAE), Color(0xFFB8D4FF), Color(0xFF0F2F66))
    WinlatorThemeType.RED -> ThemePreviewColors(Color(0xFF85202A), Color(0xFFA83A43), Color(0xFFFFC2C6), Color(0xFF60161D))
    WinlatorThemeType.PURPLE -> ThemePreviewColors(Color(0xFF4A2A8C), Color(0xFF6845AC), Color(0xFFDCC9FF), Color(0xFF351E66))
    WinlatorThemeType.GREEN -> ThemePreviewColors(Color(0xFF175A38), Color(0xFF2E7A52), Color(0xFFB8E6C8), Color(0xFF104028))
}

internal data class ThemePreviewColors(
    val background: Color,
    val surface: Color,
    val accent: Color,
    val outline: Color
)

internal fun winlatorThemePreview(theme: WinlatorThemeType): ThemePreviewColors = when (theme) {
    WinlatorThemeType.WHITE -> ThemePreviewColors(
        background = Color(0xFFF5F6F8), surface = Color.White,
        accent = Color(0xFF25272D), outline = Color(0xFFB9BBC2)
    )
    WinlatorThemeType.BLACK -> ThemePreviewColors(
        background = Color(0xFF06070A), surface = Color(0xFF17181E),
        accent = Color(0xFFF2F2F4), outline = Color(0xFF41434D)
    )
    WinlatorThemeType.AMOLED -> ThemePreviewColors(
        background = Color.Black, surface = Color(0xFF080808),
        accent = Color.White, outline = Color(0xFF2A2A2A)
    )
    WinlatorThemeType.BLUE -> ThemePreviewColors(
        background = Color(0xFF050A12), surface = Color(0xFF101B2B),
        accent = Color(0xFF82B8FF), outline = Color(0xFF355174)
    )
    WinlatorThemeType.RED -> ThemePreviewColors(
        background = Color(0xFF0C0607), surface = Color(0xFF211113),
        accent = Color(0xFFFF8A8F), outline = Color(0xFF6E353A)
    )
    WinlatorThemeType.PURPLE -> ThemePreviewColors(
        background = Color(0xFF0E0A13), surface = Color(0xFF241C2D),
        accent = Color(0xFFD0BCFF), outline = Color(0xFF675A78)
    )
    WinlatorThemeType.GREEN -> ThemePreviewColors(
        background = Color(0xFF060B08), surface = Color(0xFF15201A),
        accent = Color(0xFF9DC9A8), outline = Color(0xFF4A6352)
    )
}

/** Interface colour: tints backgrounds, cards and outlines of the whole app. */
@Composable
private fun TintPalette(theme: WinlatorThemeType) {
    val context = LocalContext.current
    Text(uiStr(R.string.l_thm_tint), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Text(uiStr(R.string.l_thm_tint_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
    Swatches(
        values = listOf(0) + WINLATOR_TINTS,
        selected = WinlatorThemeManager.tint,
        colorOf = { if (it == 0) winlatorThemePreview(theme).surface else Color(it) },
        onPick = { WinlatorThemeManager.setTint(context, it) },
        wheelTitle = uiStr(R.string.l_thm_tint)
    )
}

/** Accent colour palette: the interface / theme colour or one of the swatches. */
@Composable
private fun AccentPalette(theme: WinlatorThemeType) {
    val context = LocalContext.current
    val light = theme == WinlatorThemeType.WHITE
    val tint = WinlatorThemeManager.tint
    Text(uiStr(R.string.l_thm_accent), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Text(uiStr(R.string.l_thm_accent_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
    Swatches(
        values = listOf(0) + WINLATOR_ACCENTS,
        selected = WinlatorThemeManager.accent,
        colorOf = {
            when {
                it != 0 -> accentFor(it, light)
                tint != 0 -> accentFor(tint, light)
                else -> winlatorThemePreview(theme).accent
            }
        },
        onPick = { WinlatorThemeManager.setAccent(context, it) },
        wheelTitle = uiStr(R.string.l_thm_accent)
    )
}

/**
 * Round colour swatches, 7 per row; 0 is the "A" (automatic) swatch. A colour picked on the
 * wheel shows as its own swatch; the rainbow swatch at the end opens the wheel.
 */
@Composable
private fun Swatches(
    values: List<Int>, selected: Int, colorOf: (Int) -> Color, onPick: (Int) -> Unit,
    wheelTitle: String = uiStr(R.string.l_thm_wheel)
) {
    var wheel by remember { mutableStateOf(false) }
    val custom = selected != 0 && selected !in values
    val items: List<Int?> = values + (if (custom) listOf(selected) else emptyList()) + listOf(null)
    val ring = MaterialTheme.colorScheme.onBackground
    val idle = MaterialTheme.colorScheme.outlineVariant
    items.chunked(7).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { argb ->
                if (argb == null) {
                    Box(Modifier.size(38.dp).swatchFrame(false, ring, idle).clickable { wheel = true },
                        contentAlignment = Alignment.Center) {
                        RainbowSwatch(Modifier.size(36.dp))
                    }
                } else {
                val color = if (argb == selected && custom) Color(argb) else colorOf(argb)
                val isOn = selected == argb
                val ink = if (color.luminance() > 0.45f) Color.Black else Color.White
                Box(
                    Modifier.size(38.dp)
                        .background(color, CircleShape)
                        .swatchFrame(isOn, ring, idle)
                        .clickable { onPick(argb) },
                    contentAlignment = Alignment.Center
                ) {
                    if (argb == 0) Text("A", fontWeight = FontWeight.Bold, color = ink)
                    else if (isOn) Icon(Icons.Outlined.Check, null, tint = ink, modifier = Modifier.size(18.dp))
                }
                }
            }
        }
    }
    if (wheel) ColorWheelDialog(wheelTitle, selected, onDismiss = { wheel = false }, onPick = onPick)
}
