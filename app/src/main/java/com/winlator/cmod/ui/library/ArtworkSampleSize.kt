package com.winlator.cmod.ui.library

/** BitmapFactory rounds samples down to powers of two. Bound the decoded long edge. */
internal fun artworkSampleSize(longEdge: Int, maxSide: Int): Int {
    require(maxSide > 0)
    var sample = 1
    while (longEdge.toLong() > maxSide.toLong() * sample && sample < (1 shl 30)) sample *= 2
    return sample
}
