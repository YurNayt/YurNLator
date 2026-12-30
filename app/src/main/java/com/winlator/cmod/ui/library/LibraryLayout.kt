package com.winlator.cmod.ui.library

import kotlin.math.ceil
import kotlin.math.roundToInt

internal const val COVER_GAP_DP = 8

// Fit whole covers between the side margins. A short viewport can show more columns.
internal fun carouselCoverWidth(widthDp: Float, heightDp: Float): Float {
    val heightLimit = ceil((widthDp + COVER_GAP_DP) / (heightDp / 1.5f + COVER_GAP_DP)).toInt()
    val columns = maxOf(4, (widthDp / 184f).roundToInt(), heightLimit)
    val width = (widthDp - COVER_GAP_DP * (columns - 1)) / columns
    return minOf(width, heightDp / 1.5f).coerceAtLeast(1f)
}
