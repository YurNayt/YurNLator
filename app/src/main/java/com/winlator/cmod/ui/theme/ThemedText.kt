package com.winlator.cmod.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

internal val LocalSecondaryFont = compositionLocalOf<SecondaryFont?> { null }

internal class SecondaryFont(face: Typeface, bold: Boolean, italic: Boolean,
                             private val digits: Boolean, private val symbols: Boolean) {
    private val regular = SpanStyle(fontFamily = FontFamily(Typeface.create(face,
        (if (bold) Typeface.BOLD else Typeface.NORMAL) or (if (italic) Typeface.ITALIC else 0))))
    private val strong = SpanStyle(fontFamily = FontFamily(Typeface.create(face,
        if (italic) Typeface.BOLD_ITALIC else Typeface.BOLD)))

    fun apply(source: AnnotatedString, bold: Boolean): AnnotatedString {
        var result: AnnotatedString.Builder? = null
        FontRuns.secondary(source.text, digits, symbols) { start, end ->
            val builder = result ?: AnnotatedString.Builder(source).also { result = it }
            builder.addStyle(if (bold) strong else regular, start, end)
        }
        return result?.toAnnotatedString() ?: source
    }
}

/** Reuse the measured glyphs, including wrapping and ellipses, with one accessible text node. */
@Composable
internal fun ThemedText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    style: TextStyle = LocalTextStyle.current,
    useOutline: Boolean = true
) {
    val secondary = if (fontFamily == null) LocalSecondaryFont.current else null
    val bold = (fontWeight ?: style.fontWeight ?: FontWeight.Normal) >= FontWeight.SemiBold
    val mixed = if (secondary != null) remember(text, secondary, bold) {
        secondary.apply(AnnotatedString(text), bold)
    } else null
    WithTextOutline(modifier, style, useOutline) { outlined, report ->
        if (mixed != null) Text(mixed, modifier = outlined, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap,
            maxLines = maxLines, minLines = minLines, onTextLayout = report ?: {}, style = style)
        else Text(text, modifier = outlined, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
            overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = report,
            style = style)
    }
}

@Composable
internal fun ThemedText(text: AnnotatedString, style: TextStyle) {
    val secondary = LocalSecondaryFont.current
    val mixed = remember(text, secondary, style.fontWeight) {
        secondary?.apply(text, (style.fontWeight ?: FontWeight.Normal) >= FontWeight.SemiBold) ?: text
    }
    WithTextOutline(Modifier, style, true) { modifier, report ->
        Text(mixed, modifier = modifier, style = style, onTextLayout = report ?: {})
    }
}

@Composable
private fun WithTextOutline(
    modifier: Modifier,
    style: TextStyle,
    enabled: Boolean,
    content: @Composable (Modifier, ((TextLayoutResult) -> Unit)?) -> Unit
) {
    val appearance = WinlatorThemeManager.appearance
    val layout = if (enabled && appearance.textOutlineEnabled && style.drawStyle !is Stroke) {
        remember { mutableStateOf<TextLayoutResult?>(null) }
    } else null
    val outlineColor = if (appearance.textOutlineColor == 0) MaterialTheme.colorScheme.background else Color(appearance.textOutlineColor)
    val outlined = if (layout == null) modifier else modifier.drawBehind {
        layout.value?.let {
            // The normal fill covers the inner half of this centred stroke.
            drawText(it, color = outlineColor,
                drawStyle = Stroke(width = appearance.textOutlineWidth.dp.toPx(), join = StrokeJoin.Round))
        }
    }
    content(outlined, if (layout == null) null else { result -> layout.value = result })
}
