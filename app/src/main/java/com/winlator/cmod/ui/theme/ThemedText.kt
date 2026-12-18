package com.winlator.cmod.ui.theme

import androidx.compose.ui.text.AnnotatedString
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
    style: TextStyle = LocalTextStyle.current
) {
    WithTextOutline(modifier, style) { outlined, report ->
        Text(text, modifier = outlined, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
            overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = report,
            style = style)
    }
}

@Composable
internal fun ThemedText(text: AnnotatedString, style: TextStyle) {
    WithTextOutline(Modifier, style) { modifier, report ->
        Text(text, modifier = modifier, style = style, onTextLayout = report ?: {})
    }
}

@Composable
private fun WithTextOutline(
    modifier: Modifier,
    style: TextStyle,
    content: @Composable (Modifier, ((TextLayoutResult) -> Unit)?) -> Unit
) {
    val appearance = WinlatorThemeManager.appearance
    val layout = if (appearance.textOutlineEnabled && style.drawStyle !is Stroke) {
        remember { mutableStateOf<TextLayoutResult?>(null) }
    } else null
    val outlined = if (layout == null) modifier else modifier.drawBehind {
        layout.value?.let {
            // The normal fill covers the inner half of this centred stroke.
            drawText(it, color = Color(appearance.textOutlineColor),
                drawStyle = Stroke(width = appearance.textOutlineWidth.dp.toPx(), join = StrokeJoin.Round))
        }
    }
    content(outlined, if (layout == null) null else { result -> layout.value = result })
}
