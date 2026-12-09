package com.winlator.cmod.ui.library

import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.winlator.cmod.store.GameMetadata.DisplayName

object ShortcutTitle {
    private const val QUALIFIER_SCALE = .72f

    @JvmStatic
    fun forTextView(name: DisplayName): CharSequence {
        if (name.suffix.isEmpty()) return name.title
        return SpannableString(name.text).apply {
            setSpan(RelativeSizeSpan(QUALIFIER_SCALE), name.title.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    internal fun annotated(name: DisplayName) = buildAnnotatedString {
        append(name.title)
        if (name.suffix.isNotEmpty()) {
            withStyle(SpanStyle(fontSize = QUALIFIER_SCALE.em)) { append(name.suffix) }
        }
    }
}
