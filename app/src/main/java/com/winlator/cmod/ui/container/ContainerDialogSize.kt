package com.winlator.cmod.ui.container

/** All measurements are in dp, before any constraints on the content of the dialog. */
internal data class ContainerDialogSize(val width: Float, val height: Float, val railWidth: Float) {
    val landscape get() = railWidth > 0f
    // Three 48 dp quick actions, two 4 dp gaps and at least 8 dp padding on each side.
    val largeRail get() = railWidth >= 168f && height >= 284f
}

internal fun containerDialogSize(windowWidth: Float, windowHeight: Float): ContainerDialogSize {
    val landscape = windowWidth > windowHeight
    val width = if (landscape) minOf(windowWidth * .86f, 840f) else minOf(windowWidth * .90f, 600f)
    val rail = if (landscape) (width * .27f).coerceIn(168f, 206f).coerceAtMost(width * .42f) else 0f
    return ContainerDialogSize(width, windowHeight * .80f, rail)
}
