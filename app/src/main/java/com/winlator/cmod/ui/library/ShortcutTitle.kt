package com.winlator.cmod.ui.library

import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.winlator.cmod.store.GameMetadata.DisplayName

object ShortcutTitle {
    private const val QUALIFIER_SCALE = .72f

    @JvmStatic
    fun forTextView(name: DisplayName): CharSequence {
        val qualifier = name.suffix.trimStart()
        if (qualifier.isEmpty()) return name.title
        return SpannableString("${name.title}\n$qualifier").apply {
            setSpan(RelativeSizeSpan(QUALIFIER_SCALE), name.title.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    @Composable
    internal fun Lines(
        name: DisplayName,
        modifier: Modifier = Modifier,
        color: Color = Color.Unspecified,
        style: TextStyle = LocalTextStyle.current,
        fontWeight: FontWeight? = null,
        outlined: Boolean = false,
    ) {
        Column(modifier) {
            TitleText(name.title, color, style, fontWeight, maxLines = 2, outlined = outlined)
            val qualifier = name.suffix.trimStart()
            if (qualifier.isNotEmpty()) {
                val fontSize = if (style.fontSize.isSpecified) style.fontSize else MaterialTheme.typography.bodyLarge.fontSize
                val lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * QUALIFIER_SCALE else TextUnit.Unspecified
                TitleText(qualifier, color, style.copy(fontSize = fontSize * QUALIFIER_SCALE, lineHeight = lineHeight),
                    fontWeight, maxLines = 1, outlined = outlined)
            }
        }
    }

    @Composable
    private fun TitleText(
        text: String,
        color: Color,
        style: TextStyle,
        weight: FontWeight?,
        maxLines: Int,
        outlined: Boolean
    ) {
        Box {
            if (outlined && !com.winlator.cmod.ui.theme.WinlatorThemeManager.appearance.textOutlineEnabled) {
                val width = with(LocalDensity.current) { 2.dp.toPx() }
                Text(
                    text, modifier = Modifier.clearAndSetSemantics { }, color = Color.Black.copy(alpha = .9f),
                    style = style.copy(drawStyle = Stroke(width = width, join = StrokeJoin.Round)),
                    fontWeight = weight, maxLines = maxLines, overflow = TextOverflow.Ellipsis
                )
            }
            Text(text, color = color, style = style, fontWeight = weight,
                maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}
