package com.winlator.cmod.ui.library

import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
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
    ) {
        Column(modifier) {
            Text(name.title, color = color, style = style, fontWeight = fontWeight,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val qualifier = name.suffix.trimStart()
            if (qualifier.isNotEmpty()) {
                val fontSize = if (style.fontSize.isSpecified) style.fontSize else MaterialTheme.typography.bodyLarge.fontSize
                val lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * QUALIFIER_SCALE else TextUnit.Unspecified
                Text(qualifier, color = color, style = style, fontWeight = fontWeight,
                    fontSize = fontSize * QUALIFIER_SCALE, lineHeight = lineHeight,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
