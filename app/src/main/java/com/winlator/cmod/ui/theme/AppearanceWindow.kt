package com.winlator.cmod.ui.theme

import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties
import java.lang.ref.WeakReference

// Separate Compose windows can share the screen's decoded image without retaining it after use.
private var cachedWallpaper: Pair<String, WeakReference<ImageBitmap>>? = null

@Composable
internal fun rememberWallpaper(): ImageBitmap? {
    val path = WinlatorThemeManager.appearance.backgroundImagePath
    return remember(path) {
        cachedWallpaper?.takeIf { it.first == path }?.second?.get()
            ?: runCatching { loadAppearanceWallpaper(path)?.asImageBitmap() }.getOrNull()?.also {
                cachedWallpaper = path to WeakReference(it)
            }
    }
}

@Composable
internal fun Modifier.windowWallpaper(opacity: Float = WinlatorThemeManager.appearance.windowOpacity / 100f): Modifier {
    val image = rememberWallpaper() ?: return this
    val alpha = opacity * WinlatorThemeManager.appearance.backgroundImageOpacity / 100f
    if (alpha <= 0f) return this
    return clipToBounds().paint(
        remember(image) { BitmapPainter(image) },
        sizeToIntrinsics = false,
        contentScale = ContentScale.Crop,
        alpha = alpha.coerceAtMost(1f)
    )
}

@Composable
internal fun AppearanceAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation
) {
    val wallpaper = rememberWallpaper() != null && WinlatorThemeManager.appearance.backgroundImageOpacity > 0
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        properties = properties,
        shape = shape,
        tonalElevation = tonalElevation,
        modifier = if (wallpaper) Modifier.clip(shape).background(containerColor).windowWallpaper() else Modifier,
        containerColor = if (wallpaper) Color.Transparent else containerColor
    )
}
