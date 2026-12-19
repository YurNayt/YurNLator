package com.winlator.cmod.ui.theme

import android.R as AndroidR
import android.app.Activity
import android.graphics.Typeface
import androidx.compose.runtime.remember
import android.os.Build
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.unit.Dp
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.view.View
import androidx.core.view.ancestors
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import com.winlator.cmod.ui.MainWindowLayout
import androidx.appcompat.widget.Toolbar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.ColorUtils
import androidx.drawerlayout.widget.DrawerLayout
import androidx.preference.PreferenceManager
import com.google.android.material.navigation.NavigationView
import com.winlator.cmod.R

enum class WinlatorThemeType(
    val id: String,
    val displayName: String,
    val description: String
) {
    WHITE("white", "White", "Bright surfaces with dark text"),
    BLACK("black", "Black", "Balanced dark theme · Default"),
    AMOLED("amoled", "AMOLED", "Pure black background for OLED displays"),
    BLUE("blue", "Blue", "Dark interface with cool blue accents"),
    RED("red", "Red", "Dark interface with warm red accents"),
    PURPLE("purple", "Purple", "Dark interface with rich purple accents"),
    GREEN("green", "Green", "Dark interface with soft green accents");

    companion object {
        fun fromId(id: String?): WinlatorThemeType = values().firstOrNull { it.id == id } ?: BLACK
    }
}


data class WinlatorAppearance(
    val fontName: String = "Arial",
    val customFontPath: String = "",
    val secondFontEnabled: Boolean = false,
    val secondFontName: String = "Arial",
    val secondFontPath: String = "",
    val secondFontDigits: Boolean = false,
    val secondFontSymbols: Boolean = false,
    val fontColor: Int = 0,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val outlineEnabled: Boolean = true,
    val outlineCustomColor: Boolean = false,
    val outlineColor: Int = 0xFF808080.toInt(),
    val outlineWidth: Int = 1,
    val textOutlineEnabled: Boolean = false,
    val textOutlineColor: Int = 0xFF000000.toInt(),
    val textOutlineWidth: Int = 1,
    val blockShadowEnabled: Boolean = false,
    val blockShadowIntensity: Int = 50,
    val blockShadowColor: Int = 0xFF000000.toInt(),
    val customButtons: Boolean = false,
    val buttonRadius: Int = 14,
    val buttonOutlineEnabled: Boolean = true,
    val buttonOutlineCustomColor: Boolean = false,
    val buttonOutlineWidth: Int = 1,
    val buttonOutlineColor: Int = 0xFF808080.toInt(),
    val buttonShadowEnabled: Boolean = false,
    val buttonShadowColor: Int = 0xFF000000.toInt(),
    val buttonShadowIntensity: Int = 50,
    val panelColor: Int = 0,
    val panelRadius: Int = 14,
    val panelOutlineEnabled: Boolean = true,
    val panelOutlineCustomColor: Boolean = false,
    val panelOutlineColor: Int = 0xFF808080.toInt(),
    val panelOutlineWidth: Int = 1,
    val panelShadowIntensity: Int = 50,
    val panelShadowEnabled: Boolean = false,
    val panelShadowColor: Int = 0xFF000000.toInt(),
    val backgroundColor: Int = 0,
    val backgroundImagePath: String = "",
    val backgroundImageOpacity: Int = 100,
    val wallpaperTurns: Int = 0,
    val wallpaperLocked: Boolean = false,
    val windowColor: Int = 0,
    val windowTransparency: Int = 100,
    val windowRadius: Int = 14,
    val fontScalePercent: Int = 100,
    val blockColor: Int = 0,
    val blockOpacity: Int = 100,
    val panelOpacity: Int = 100,
    val cornerRadius: Int = 14
)

object WinlatorThemeManager {
    private const val PREF_KEY = "winlator_ui_theme"
    private const val PREF_ACCENT = "winlator_ui_accent"
    private const val PREF_TINT = "winlator_ui_tint"
    private const val PREF_APPEARANCE = "winlator_ui_appearance"
    private val currentState = mutableStateOf(WinlatorThemeType.BLACK)
    /** Accent colour (ARGB) over the theme, 0 = the theme's own. */
    private val accentState = androidx.compose.runtime.mutableIntStateOf(0)
    /** Colour the whole interface is tinted with (ARGB), 0 = the theme's own. */
    private val tintState = androidx.compose.runtime.mutableIntStateOf(0)
    private val appearanceState = mutableStateOf(WinlatorAppearance())
    private var initialized = false

    private fun ensureInitialized(context: Context) {
        if (initialized) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        currentState.value = WinlatorThemeType.fromId(prefs.getString(PREF_KEY, WinlatorThemeType.BLACK.id))
        accentState.intValue = prefs.getInt(PREF_ACCENT, 0)
        tintState.intValue = prefs.getInt(PREF_TINT, 0)
        appearanceState.value = runCatching {
            val json = org.json.JSONObject(prefs.getString(PREF_APPEARANCE, "{}") ?: "{}")
            WinlatorAppearance(
                fontName = json.optString("fontName", "Arial"), customFontPath = json.optString("customFontPath", ""),
                secondFontEnabled = json.optBoolean("secondFontEnabled", false),
                secondFontName = json.optString("secondFontName", "Arial"),
                secondFontPath = json.optString("secondFontPath", ""),
                secondFontDigits = json.optBoolean("secondFontDigits", false),
                secondFontSymbols = json.optBoolean("secondFontSymbols", false),
                fontColor = json.optInt("fontColor", 0), bold = json.optBoolean("bold", false), italic = json.optBoolean("italic", false),
                outlineEnabled = if (json.has("outlineModeVersion")) json.optBoolean("outlineEnabled", true) else true,
                outlineCustomColor = if (json.has("outlineModeVersion")) json.optBoolean("outlineCustomColor", false) else json.optBoolean("outlineEnabled", false), outlineColor = json.optInt("outlineColor", 0xFF808080.toInt()), outlineWidth = json.optInt("outlineWidth", 1).coerceIn(1, 8),
                textOutlineEnabled = json.optBoolean("textOutlineEnabled", json.optBoolean("textShadowEnabled", json.optBoolean("shadowEnabled", false))),
                textOutlineColor = json.optInt("textOutlineColor", json.optInt("textShadowColor", json.optInt("shadowColor", 0xFF000000.toInt()))),
                textOutlineWidth = json.optInt("textOutlineWidth", 1).coerceIn(1, 3),
                blockShadowIntensity = json.optInt("blockShadowIntensity", 50).coerceIn(0, 100),
                blockShadowEnabled = json.optBoolean("blockShadowEnabled", false), blockShadowColor = json.optInt("blockShadowColor", 0xFF000000.toInt()),
                customButtons = json.optBoolean("customButtons", false),
                buttonRadius = json.optInt("buttonRadius", 14).coerceIn(0, 30),
                buttonOutlineEnabled = json.optBoolean("buttonOutlineEnabled", true),
                buttonOutlineCustomColor = json.optBoolean("buttonOutlineCustomColor", false),
                buttonOutlineWidth = json.optInt("buttonOutlineWidth", 1).coerceIn(1, 8),
                buttonOutlineColor = json.optInt("buttonOutlineColor", 0xFF808080.toInt()),
                buttonShadowEnabled = json.optBoolean("buttonShadowEnabled", false),
                buttonShadowColor = json.optInt("buttonShadowColor", 0xFF000000.toInt()),
                buttonShadowIntensity = json.optInt("buttonShadowIntensity", 50).coerceIn(0, 100),
                panelColor = json.optInt("panelColor", 0),
                panelRadius = json.optInt("panelRadius", json.optInt("cornerRadius", 14)).coerceIn(0, 30),
                panelOutlineEnabled = json.optBoolean("panelOutlineEnabled", !json.has("outlineModeVersion") || json.optBoolean("outlineEnabled", true)),
                panelOutlineCustomColor = json.optBoolean("panelOutlineCustomColor", json.optBoolean("outlineCustomColor", json.optBoolean("outlineEnabled", false))),
                panelOutlineColor = json.optInt("panelOutlineColor", json.optInt("outlineColor", 0xFF808080.toInt())),
                panelOutlineWidth = json.optInt("panelOutlineWidth", json.optInt("outlineWidth", 1)).coerceIn(1, 8),
                panelShadowIntensity = json.optInt("panelShadowIntensity", 50).coerceIn(0, 100),
                panelShadowEnabled = json.optBoolean("panelShadowEnabled", json.optBoolean("windowShadowEnabled", false)),
                panelShadowColor = json.optInt("panelShadowColor", json.optInt("windowShadowColor", 0xFF000000.toInt())),
                backgroundColor = json.optInt("backgroundColor", 0), backgroundImagePath = json.optString("backgroundImagePath", ""),
                wallpaperTurns = Math.floorMod(json.optInt("wallpaperTurns", 0), 4),
                wallpaperLocked = json.optBoolean("wallpaperLocked", json.optBoolean("lockPortraitWallpaper", false)),
                windowColor = json.optInt("windowColor", 0),
                windowTransparency = json.optInt("windowTransparency", 100).coerceIn(0, 100),
                windowRadius = json.optInt("windowRadius", json.optInt("cornerRadius", 14)).coerceIn(0, 30),
                fontScalePercent = json.optInt("fontScalePercent", 100).coerceIn(80, 140),
                backgroundImageOpacity = json.optInt("backgroundImageOpacity", 100).coerceIn(0, 100),
                blockColor = json.optInt("blockColor", 0), blockOpacity = json.optInt("blockOpacity", 100).coerceIn(0, 100),
                panelOpacity = json.optInt("panelOpacity", 100).coerceIn(0, 100),
                cornerRadius = json.optInt("cornerRadius", 14).coerceIn(0, 30)
            )
        }.getOrDefault(WinlatorAppearance())
        initialized = true
    }

    @Composable
    fun currentTheme(): WinlatorThemeType {
        val context = LocalContext.current
        ensureInitialized(context)
        return currentState.value
    }

    fun currentTheme(context: Context): WinlatorThemeType {
        ensureInitialized(context)
        return currentState.value
    }

    /** The accent colour; read in composition, so changing it recolours the UI at once. */
    val accent: Int get() = accentState.intValue

    fun accent(context: Context): Int { ensureInitialized(context); return accentState.intValue }

    fun setAccent(context: Context, argb: Int) {
        ensureInitialized(context)
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit().putInt(PREF_ACCENT, argb).apply()
        accentState.intValue = argb
    }

    /** The interface colour; read in composition like [accent]. */
    val tint: Int get() = tintState.intValue

    fun setTint(context: Context, argb: Int) {
        ensureInitialized(context)
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit().putInt(PREF_TINT, argb).apply()
        tintState.intValue = argb
    }

    fun setTheme(context: Context, theme: WinlatorThemeType) {
        ensureInitialized(context)
        if (currentState.value == theme) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit()
            .putString(PREF_KEY, theme.id)
            .apply()
        currentState.value = theme
    }

    val appearance: WinlatorAppearance get() = appearanceState.value
    fun appearance(context: Context): WinlatorAppearance { ensureInitialized(context); return appearanceState.value }
    fun setAppearance(context: Context, value: WinlatorAppearance) {
        ensureInitialized(context)
        val safe = value.copy(cornerRadius = value.cornerRadius.coerceIn(0, 30))
        val json = org.json.JSONObject().apply {
            put("fontName", safe.fontName); put("customFontPath", safe.customFontPath); put("fontColor", safe.fontColor)
            put("secondFontEnabled", safe.secondFontEnabled)
            put("secondFontName", safe.secondFontName)
            put("secondFontPath", safe.secondFontPath)
            put("secondFontDigits", safe.secondFontDigits)
            put("secondFontSymbols", safe.secondFontSymbols)
            put("bold", safe.bold); put("italic", safe.italic)
            put("outlineModeVersion", 1); put("outlineEnabled", safe.outlineEnabled); put("outlineCustomColor", safe.outlineCustomColor); put("outlineColor", safe.outlineColor); put("outlineWidth", safe.outlineWidth.coerceIn(1, 8))
            put("textOutlineEnabled", safe.textOutlineEnabled); put("textOutlineColor", safe.textOutlineColor); put("textOutlineWidth", safe.textOutlineWidth)
            put("blockShadowIntensity", safe.blockShadowIntensity.coerceIn(0, 100))
            put("blockShadowEnabled", safe.blockShadowEnabled); put("blockShadowColor", safe.blockShadowColor)
            put("panelColor", safe.panelColor)
            put("customButtons", safe.customButtons)
            put("buttonRadius", safe.buttonRadius)
            put("buttonOutlineEnabled", safe.buttonOutlineEnabled)
            put("buttonOutlineCustomColor", safe.buttonOutlineCustomColor)
            put("buttonOutlineWidth", safe.buttonOutlineWidth)
            put("buttonOutlineColor", safe.buttonOutlineColor)
            put("buttonShadowEnabled", safe.buttonShadowEnabled)
            put("buttonShadowColor", safe.buttonShadowColor)
            put("buttonShadowIntensity", safe.buttonShadowIntensity)
            put("panelRadius", safe.panelRadius)
            put("panelOutlineEnabled", safe.panelOutlineEnabled)
            put("panelOutlineCustomColor", safe.panelOutlineCustomColor)
            put("panelOutlineColor", safe.panelOutlineColor)
            put("panelOutlineWidth", safe.panelOutlineWidth)
            put("panelShadowIntensity", safe.panelShadowIntensity)
            put("panelShadowEnabled", safe.panelShadowEnabled); put("panelShadowColor", safe.panelShadowColor)
            put("backgroundColor", safe.backgroundColor); put("backgroundImagePath", safe.backgroundImagePath)
            put("wallpaperTurns", safe.wallpaperTurns)
            put("wallpaperLocked", safe.wallpaperLocked)
            put("windowColor", safe.windowColor)
            put("windowTransparency", safe.windowTransparency)
            put("windowRadius", safe.windowRadius)
            put("fontScalePercent", safe.fontScalePercent)
            put("backgroundImageOpacity", safe.backgroundImageOpacity); put("blockColor", safe.blockColor)
            put("blockOpacity", safe.blockOpacity); put("panelOpacity", safe.panelOpacity)
            put("cornerRadius", safe.cornerRadius)
        }
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit().putString(PREF_APPEARANCE, json.toString()).apply()
        appearanceState.value = safe
    }
}

private val BlackColors = darkColorScheme(
    primary = Color(0xFFF4F4F6), onPrimary = Color(0xFF090A0D),
    primaryContainer = Color(0xFF303138), onPrimaryContainer = Color(0xFFF7F7F8),
    secondary = Color(0xFFC7C8CF), onSecondary = Color(0xFF111217),
    secondaryContainer = Color(0xFF24252B), onSecondaryContainer = Color(0xFFE7E7EA),
    background = Color(0xFF06070A), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF101116), onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1C1D23), onSurfaceVariant = Color(0xFFA8A9B1),
    outline = Color(0xFF41434D), outlineVariant = Color(0xFF2A2B32),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val AmoledColors = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF191919), onPrimaryContainer = Color.White,
    secondary = Color(0xFFD0D0D0), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF101010), onSecondaryContainer = Color(0xFFECECEC),
    background = Color.Black, onBackground = Color(0xFFF7F7F7),
    surface = Color(0xFF050505), onSurface = Color(0xFFF7F7F7),
    surfaceVariant = Color(0xFF0D0D0D), onSurfaceVariant = Color(0xFFAAAAAA),
    outline = Color(0xFF383838), outlineVariant = Color(0xFF202020),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val WhiteColors = lightColorScheme(
    primary = Color(0xFF23252B), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E3E8), onPrimaryContainer = Color(0xFF17191E),
    secondary = Color(0xFF555861), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E8EC), onSecondaryContainer = Color(0xFF26282E),
    background = Color(0xFFF5F6F8), onBackground = Color(0xFF18191D),
    surface = Color.White, onSurface = Color(0xFF18191D),
    surfaceVariant = Color(0xFFE8E9ED), onSurfaceVariant = Color(0xFF60636B),
    outline = Color(0xFF92959D), outlineVariant = Color(0xFFD1D3D8),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val BlueColors = darkColorScheme(
    primary = Color(0xFF82B8FF), onPrimary = Color(0xFF001B3A),
    primaryContainer = Color(0xFF173A63), onPrimaryContainer = Color(0xFFD5E7FF),
    secondary = Color(0xFFAFC9EA), onSecondary = Color(0xFF102033),
    secondaryContainer = Color(0xFF17283D), onSecondaryContainer = Color(0xFFD3E5FF),
    background = Color(0xFF050A12), onBackground = Color(0xFFF2F6FC),
    surface = Color(0xFF0C1320), onSurface = Color(0xFFF2F6FC),
    surfaceVariant = Color(0xFF121D2D), onSurfaceVariant = Color(0xFFA9B9CD),
    outline = Color(0xFF45617F), outlineVariant = Color(0xFF25384F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val RedColors = darkColorScheme(
    primary = Color(0xFFFF8A8F), onPrimary = Color(0xFF3C0006),
    primaryContainer = Color(0xFF662128), onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFFE7B7BA), onSecondary = Color(0xFF301416),
    secondaryContainer = Color(0xFF432326), onSecondaryContainer = Color(0xFFFFDADB),
    background = Color(0xFF0C0607), onBackground = Color(0xFFFFF2F2),
    surface = Color(0xFF160B0D), onSurface = Color(0xFFFFF2F2),
    surfaceVariant = Color(0xFF241214), onSurfaceVariant = Color(0xFFCDB0B2),
    outline = Color(0xFF74454A), outlineVariant = Color(0xFF45292C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val PurpleColors = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    background = Color(0xFF0E0A13), onBackground = Color(0xFFE9E1EC),
    surface = Color(0xFF17111E), onSurface = Color(0xFFE9E1EC),
    surfaceVariant = Color(0xFF241C2D), onSurfaceVariant = Color(0xFFCCC2DC),
    outline = Color(0xFF958DA0), outlineVariant = Color(0xFF494151),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val GreenColors = darkColorScheme(
    primary = Color(0xFF9DC9A8), onPrimary = Color(0xFF0B2414),
    primaryContainer = Color(0xFF234430), onPrimaryContainer = Color(0xFFD3EBD9),
    secondary = Color(0xFFB4CCB9), onSecondary = Color(0xFF15241A),
    secondaryContainer = Color(0xFF1F3125), onSecondaryContainer = Color(0xFFD0E6D5),
    background = Color(0xFF060B08), onBackground = Color(0xFFF0F5F1),
    surface = Color(0xFF0D1510), onSurface = Color(0xFFF0F5F1),
    surfaceVariant = Color(0xFF15201A), onSurfaceVariant = Color(0xFFAEC2B3),
    outline = Color(0xFF4A6352), outlineVariant = Color(0xFF26362C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

/**
 * The theme's colours, tinted with the interface colour and then given the accent colour
 * (Settings > Appearance). With no accent of its own, the interface colour is the accent too.
 */
internal fun winlatorColorScheme(theme: WinlatorThemeType): ColorScheme {
    val light = theme == WinlatorThemeType.WHITE
    val tint = WinlatorThemeManager.tint
    val accent = WinlatorThemeManager.accent.takeIf { it != 0 } ?: tint
    val base = baseColorScheme(theme).withTint(tint, light, theme == WinlatorThemeType.AMOLED).withAccent(accent, light)
    val appearance = WinlatorThemeManager.appearance
    val customText = appearance.fontColor.takeIf { it != 0 }?.let { Color(it) }
    val block = appearance.blockColor.takeIf { it != 0 }?.let { Color(it) }
    val blockAlpha = appearance.blockOpacity.coerceIn(0, 100) / 100f
    val background = appearance.backgroundColor.takeIf { it != 0 }?.let { Color(it) } ?: base.background
    return base.copy(
        background = background,
        surface = (block ?: base.surface).copy(alpha = blockAlpha),
        surfaceVariant = (block?.let { androidx.compose.ui.graphics.lerp(it, background, 0.22f) } ?: base.surfaceVariant).copy(alpha = blockAlpha),
        surfaceContainerLowest = (block ?: base.surfaceContainerLowest).copy(alpha = blockAlpha),
        surfaceContainerLow = (block?.let { androidx.compose.ui.graphics.lerp(it, background, 0.10f) } ?: base.surfaceContainerLow).copy(alpha = blockAlpha),
        surfaceContainer = (block?.let { androidx.compose.ui.graphics.lerp(it, background, 0.18f) } ?: base.surfaceContainer).copy(alpha = blockAlpha),
        surfaceContainerHigh = (block?.let { androidx.compose.ui.graphics.lerp(it, background, 0.26f) } ?: base.surfaceContainerHigh).copy(alpha = blockAlpha),
        surfaceContainerHighest = (block?.let { androidx.compose.ui.graphics.lerp(it, background, 0.34f) } ?: base.surfaceContainerHighest).copy(alpha = blockAlpha),
        onBackground = customText ?: base.onBackground,
        onSurface = customText ?: base.onSurface,
        onSurfaceVariant = customText?.copy(alpha = 0.72f) ?: base.onSurfaceVariant
    )
}

/** Interface colour swatches (the accent swatches without the neutral white). */
val WINLATOR_TINTS: List<Int> get() = WINLATOR_ACCENTS.dropLast(1)

/**
 * Backgrounds, cards, outlines and secondary text take on the interface colour; text stays
 * readable since only a small share of the colour is mixed into each tone.
 */
private fun ColorScheme.withTint(argb: Int, light: Boolean, amoled: Boolean): ColorScheme {
    if (argb == 0) return this
    val c = Color(argb)
    fun mix(base: Color, k: Float) = androidx.compose.ui.graphics.lerp(base, c, k)
    val s = if (light) 0.75f else 1f
    return copy(
        background = if (amoled) background else mix(background, 0.07f * s),
        surface = mix(surface, (if (amoled) 0.05f else 0.10f) * s),
        surfaceVariant = mix(surfaceVariant, 0.14f * s),
        surfaceContainerLowest = mix(background, 0.05f * s),
        surfaceContainerLow = mix(surface, 0.08f * s),
        surfaceContainer = mix(surface, 0.11f * s),
        surfaceContainerHigh = mix(surfaceVariant, 0.13f * s),
        surfaceContainerHighest = mix(surfaceVariant, 0.17f * s),
        surfaceBright = mix(surfaceVariant, 0.18f * s),
        surfaceDim = mix(background, 0.06f * s),
        inverseSurface = mix(inverseSurface, 0.10f),
        secondaryContainer = mix(secondaryContainer, 0.20f * s),
        onSecondaryContainer = mix(onSecondaryContainer, 0.15f),
        tertiary = mix(tertiary, 0.5f),
        tertiaryContainer = mix(tertiaryContainer, 0.25f * s),
        onBackground = mix(onBackground, 0.05f),
        onSurface = mix(onSurface, 0.05f),
        onSurfaceVariant = mix(onSurfaceVariant, 0.28f),
        outline = mix(outline, 0.32f),
        outlineVariant = mix(outlineVariant, 0.22f * s)
    )
}

/** Accent swatches of the palette (dark-theme shades; a light theme gets them darker). */
val WINLATOR_ACCENTS: List<Int> = listOf(
    0xFF82B8FF, 0xFF7FD3F5, 0xFF6FD6C4, 0xFF9DC9A8, 0xFFB5D46A, 0xFFF2D06B,
    0xFFFFB074, 0xFFFF7A1A, 0xFFFF8A8F, 0xFFF48FB1, 0xFFD0BCFF, 0xFFB9B4F5, 0xFFF4F4F6
).map { it.toInt() }

internal fun accentFor(argb: Int, light: Boolean): Color =
    if (light) androidx.compose.ui.graphics.lerp(Color(argb), Color.Black, 0.45f) else Color(argb)

internal fun accentOutlineColor(outline: Int, accent: Int): Int =
    ColorUtils.blendARGB(outline, accent, 0.25f)

private fun ColorScheme.withAccent(argb: Int, light: Boolean): ColorScheme {
    if (argb == 0) return this
    val a = accentFor(argb, light)
    val onA = if (a.luminance() > 0.45f) Color(0xFF111215) else Color.White
    val container = androidx.compose.ui.graphics.lerp(a, if (light) Color.White else Color.Black, 0.6f)
    return copy(
        primary = a, onPrimary = onA,
        primaryContainer = container, onPrimaryContainer = if (light) Color(0xFF15161A) else Color(0xFFF2F3F5),
        secondary = androidx.compose.ui.graphics.lerp(secondary, a, 0.35f)
    )
}

private fun baseColorScheme(theme: WinlatorThemeType): ColorScheme = when (theme) {
    WinlatorThemeType.WHITE -> WhiteColors
    WinlatorThemeType.BLACK -> BlackColors
    WinlatorThemeType.AMOLED -> AmoledColors
    WinlatorThemeType.BLUE -> BlueColors
    WinlatorThemeType.RED -> RedColors
    WinlatorThemeType.PURPLE -> PurpleColors
    WinlatorThemeType.GREEN -> GreenColors
}

internal fun interfaceTypeface(name: String, path: String): Typeface = runCatching {
    if (path.isNotEmpty()) Typeface.createFromFile(path)
    else Typeface.create(when (name.lowercase()) {
        "times new roman", "noto serif", "serif" -> "serif"
        "courier new", "monospace" -> "monospace"
        "cursive" -> "cursive"
        else -> "sans-serif"
    }, Typeface.NORMAL)
}.getOrDefault(Typeface.DEFAULT)

@Composable
private fun InterfaceTheme(colors: ColorScheme, content: @Composable () -> Unit) {
    val a = WinlatorThemeManager.appearance
    val primary = remember(a.fontName, a.customFontPath) { interfaceTypeface(a.fontName, a.customFontPath) }
    val typography = remember(primary, a.bold, a.italic) { themeTypography(primary, a) }
    val secondary = if (a.secondFontEnabled) {
        val face = remember(a.secondFontName, a.secondFontPath) { interfaceTypeface(a.secondFontName, a.secondFontPath) }
        remember(face, a.bold, a.italic, a.secondFontDigits, a.secondFontSymbols) {
            SecondaryFont(face, a.bold, a.italic, a.secondFontDigits, a.secondFontSymbols)
        }
    } else null
    // Base this on the system scale so nested overlay themes never multiply the adjustment twice.
    val density = LocalDensity.current.density
    val scale = LocalConfiguration.current.fontScale * a.fontScalePercent / 100f
    val scaled = remember(density, scale) { Density(density, scale) }
    CompositionLocalProvider(LocalSecondaryFont provides secondary, LocalDensity provides scaled) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = themeShapes(), content = content)
    }
}

private fun themeTypography(baseTypeface: Typeface, appearance: WinlatorAppearance): Typography {
    fun text(size: Int, line: Int, defaultWeight: FontWeight = FontWeight.Normal, spacing: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified): TextStyle {
        val bold = appearance.bold || defaultWeight.weight >= FontWeight.SemiBold.weight
        val styleBits = (if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL) or
            (if (appearance.italic) android.graphics.Typeface.ITALIC else android.graphics.Typeface.NORMAL)
        // Pre-style the Android Typeface so fallback glyphs (especially Cyrillic) receive the
        // same bold/italic treatment when a custom font lacks those glyphs or style faces.
        val styledFamily = FontFamily(Typeface.create(baseTypeface, styleBits))
        return TextStyle(fontFamily = styledFamily, fontWeight = FontWeight.Normal,
            fontStyle = androidx.compose.ui.text.font.FontStyle.Normal,
            fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing)
    }
    return Typography(
        displayLarge = text(57, 64), displayMedium = text(45, 52), displaySmall = text(36, 44, FontWeight.SemiBold, (-0.6).sp),
        headlineLarge = text(32, 40, FontWeight.SemiBold), headlineMedium = text(28, 36, FontWeight.SemiBold), headlineSmall = text(24, 32, FontWeight.SemiBold),
        titleLarge = text(22, 28, FontWeight.Medium), titleMedium = text(16, 24, FontWeight.Medium), titleSmall = text(14, 20, FontWeight.Medium),
        bodyLarge = text(16, 24), bodyMedium = text(14, 20), bodySmall = text(12, 16),
        labelLarge = text(14, 20, FontWeight.Medium), labelMedium = text(12, 16, FontWeight.Medium), labelSmall = text(11, 16, FontWeight.Medium)
    )
}

@Composable
internal fun appearanceBorder(default: androidx.compose.foundation.BorderStroke?): androidx.compose.foundation.BorderStroke? {
    val appearance = WinlatorThemeManager.appearance
    if (!appearance.outlineEnabled) return null
    val width = appearance.outlineWidth.coerceIn(1, 8).dp
    return if (appearance.outlineCustomColor)
        androidx.compose.foundation.BorderStroke(width, Color(appearance.outlineColor))
    else default?.let { androidx.compose.foundation.BorderStroke(width, it.brush) }
}

@Composable
internal fun Modifier.appearanceSurfaceEffect(shape: androidx.compose.ui.graphics.Shape, panel: Boolean = false): Modifier {
    val appearance = WinlatorThemeManager.appearance
    val enabled = if (panel) appearance.panelShadowEnabled else appearance.blockShadowEnabled
    val intensity = (if (panel) appearance.panelShadowIntensity else appearance.blockShadowIntensity).coerceIn(0, 100) / 100f
    val color = Color(if (panel) appearance.panelShadowColor else appearance.blockShadowColor)
    return if (enabled) contourShadow(shape, color, intensity) else this
}

internal fun Modifier.contourShadow(shape: androidx.compose.ui.graphics.Shape, color: Color, intensity: Float): Modifier {
    if (intensity <= 0f) return this
    // Keep the entire interior clear even for unfilled chips and translucent cards.
    return drawWithCache {
        val path = Path()
        path.addOutline(shape.createOutline(size, layoutDirection, this))
        // Stay within the 6 dp gap between adjacent category tiles.
        val rings = List(6) { i ->
            val weight = (6 - i) / 6f
            val tint = color.copy(alpha = color.alpha * intensity * weight * 0.30f)
            tint to Stroke(width = ((i + 1) * 1.5f).dp.toPx())
        }
        val offset = 1.5.dp.toPx()
        onDrawBehind {
            clipPath(path, clipOp = ClipOp.Difference) {
                translate(top = offset) {
                    for ((tint, stroke) in rings) drawPath(path, tint, style = stroke)
                }
            }
        }
    }
}

// MEIZU 21 on Android 16 aborts in libllvm-qgl while HWUI compiles AAStrokeRectOp.
// Keep the stored zero and use a subpixel bevel to force a path instead of a stroked rect.
internal val avoidRectStroke = Build.VERSION.SDK_INT >= 36 &&
    Build.MANUFACTURER.equals("meizu", ignoreCase = true) &&
    (Build.MODEL.equals("MEIZU 21", ignoreCase = true) || Build.SOC_MODEL.equals("SM8650", ignoreCase = true))

internal fun appearanceShape(radius: Dp): CornerBasedShape =
    if (avoidRectStroke && radius == 0.dp) CutCornerShape(0.25f) else RoundedCornerShape(radius)

internal fun themeShapes(): Shapes {
    val radius = WinlatorThemeManager.appearance.cornerRadius.dp
    return Shapes(
        extraSmall = appearanceShape(radius * 0.4f), small = appearanceShape(radius * 0.65f),
        medium = appearanceShape(radius), large = appearanceShape(radius), extraLarge = appearanceShape(radius)
    )
}

internal val LocalWallpaperVisible = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun WinlatorTheme(content: @Composable () -> Unit) {
    val theme = WinlatorThemeManager.currentTheme()
    val colors = winlatorColorScheme(theme)
    val appearance = WinlatorThemeManager.appearance
    ApplySystemBarAppearance(theme)
    val wallpaper = rememberWallpaper()
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val backdrop = if (landscape && appearance.backgroundImageOpacity > 0) wallpaper?.asAndroidBitmap() else null
    val shared = backdrop != null && LocalView.current.ancestors.any {
        it is View && it.id == R.id.FLFragmentContainer
    }
    val rotation = wallpaperRotation()
    ApplyLegacyChrome(colors, backdrop, appearance.backgroundImageOpacity, rotation)
    InterfaceTheme(colors) {
        Surface(
            color = if (shared) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            androidx.compose.foundation.layout.Box {
                if (!shared && wallpaper != null) androidx.compose.foundation.layout.Box(
                    Modifier.matchParentSize().paintWallpaper(wallpaper, appearance.backgroundImageOpacity / 100f, rotation)
                )
                CompositionLocalProvider(LocalWallpaperVisible provides
                    (wallpaper != null && appearance.backgroundImageOpacity > 0)) {
                    content()
                }
            }
        }
    }
}

internal fun loadAppearanceWallpaper(path: String): android.graphics.Bitmap? {
    if (path.isEmpty()) return null
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, options)
    val maxEdge = 2048
    var sample = 1
    while (options.outWidth / sample > maxEdge || options.outHeight / sample > maxEdge) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}

@Composable
fun WinZTheme(content: @Composable () -> Unit) = WinlatorTheme(content)

/**
 * The app's colours and type for something drawn over a screen (a banner, a toast): no background
 * of its own. [WinlatorTheme] fills its whole area with the screen colour, which put an opaque
 * rectangle behind a see-through card.
 */
@Composable
fun WinZOverlayTheme(content: @Composable () -> Unit) {
    val colors = winlatorColorScheme(WinlatorThemeManager.currentTheme())
    InterfaceTheme(colors) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) { content() }
    }
}

@Composable
private fun ApplySystemBarAppearance(theme: WinlatorThemeType) {
    val activity = LocalContext.current.findActivity() ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: activity.window
    DisposableEffect(window, theme) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val light = theme == WinlatorThemeType.WHITE
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
        onDispose { }
    }
}

@Composable
private fun ApplyLegacyChrome(colors: ColorScheme, backdrop: android.graphics.Bitmap?, opacity: Int, rotation: Int) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, colors, backdrop, opacity, rotation) {
        activity?.let { host ->
            val background = colors.background.toArgb()
            val surface = colors.surface.toArgb()
            val onSurface = colors.onSurface.toArgb()

            host.window.decorView.setBackgroundColor(background)
            host.findViewById<DrawerLayout>(R.id.DrawerLayout)?.let { drawerLayout ->
                drawerLayout.setBackgroundColor(background)
                if (drawerLayout.childCount > 0) {
                    drawerLayout.getChildAt(0)?.setBackgroundColor(background)
                }
            }
            val main = host.findViewById<MainWindowLayout>(R.id.MainWindowContent)
            main?.setLandscapeWallpaper(backdrop, opacity, rotation)
            host.findViewById<View>(R.id.FLFragmentContainer)?.setBackgroundColor(
                if (main != null && backdrop != null) android.graphics.Color.TRANSPARENT else background
            )

            val toolbar = host.findViewById<Toolbar>(R.id.Toolbar)
            toolbar?.setBackgroundColor(surface)
            toolbar?.setTitleTextColor(onSurface)
            toolbar?.navigationIcon = toolbar?.navigationIcon?.mutate()?.apply { setTint(onSurface) }
            toolbar?.menu?.let { menu ->
                for (i in 0 until menu.size()) {
                    menu.getItem(i).icon?.mutate()?.setTint(onSurface)
                }
            }

            val selectedStates = arrayOf(
                intArrayOf(AndroidR.attr.state_checked),
                intArrayOf()
            )
            val navColors = intArrayOf(colors.primary.toArgb(), colors.onSurfaceVariant.toArgb())
            val tint = ColorStateList(selectedStates, navColors)

            host.findViewById<NavigationView>(R.id.NavigationView)?.let { drawer ->
                drawer.setBackgroundColor(surface)
                drawer.itemIconTintList = tint
                drawer.itemTextColor = ColorStateList.valueOf(onSurface)
            }
        }
        onDispose { }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Theme colours for the View-based parts (toolbar menus) that Compose doesn't draw. */
object ThemeColors {
    /** Icons and text on the top bar: dark in the white theme, light in the dark ones. */
    @JvmStatic
    fun onSurface(context: Context): Int =
        winlatorColorScheme(WinlatorThemeManager.currentTheme(context)).onSurface.toArgb()
}
