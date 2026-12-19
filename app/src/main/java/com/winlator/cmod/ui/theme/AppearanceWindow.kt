package com.winlator.cmod.ui.theme

import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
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
internal fun wallpaperRotation(): Int {
    if (!WinlatorThemeManager.appearance.lockPortraitWallpaper ||
        LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) return 0
    return if (LocalView.current.display?.rotation == android.view.Surface.ROTATION_270) 90 else -90
}

// Use the same centre crop in Compose windows and across the landscape navigation rail.
internal fun drawWallpaper(canvas: Canvas, image: Bitmap, width: Float, height: Float,
                           rotation: Int, paint: Paint, destination: RectF) {
    val w = if (rotation == 0) width else height
    val h = if (rotation == 0) height else width
    val scale = maxOf(w / image.width, h / image.height)
    val x = image.width * scale / 2f
    val y = image.height * scale / 2f
    destination.set(-x, -y, x, y)
    val save = canvas.save()
    canvas.translate(width / 2f, height / 2f)
    canvas.rotate(rotation.toFloat())
    canvas.drawBitmap(image, null, destination, paint)
    canvas.restoreToCount(save)
}

@Composable
internal fun Modifier.paintWallpaper(image: ImageBitmap, opacity: Float): Modifier {
    if (opacity <= 0f) return this
    val rotation = wallpaperRotation()
    return clipToBounds().drawWithCache {
        val bitmap = image.asAndroidBitmap()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * opacity).toInt().coerceIn(0, 255) }
        val destination = RectF()
        onDrawBehind {
            drawWallpaper(drawContext.canvas.nativeCanvas, bitmap, size.width, size.height, rotation, paint, destination)
        }
    }
}

@Composable
internal fun windowShape(): Shape = appearanceShape(WinlatorThemeManager.appearance.windowRadius.dp)

@Composable
internal fun windowFill(base: Color): Color {
    val color = WinlatorThemeManager.appearance.windowColor
    return if (color == 0) base.copy(alpha = 1f) else Color(color).copy(alpha = 1f)
}

@Composable
internal fun Modifier.windowWallpaper(): Modifier {
    val image = rememberWallpaper() ?: return this
    val a = WinlatorThemeManager.appearance
    // Only the image fades. The surface beneath it always covers the underlying screen.
    return paintWallpaper(image, a.windowTransparency * a.backgroundImageOpacity / 10000f)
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
    shape: Shape = windowShape(),
    containerColor: Color = AlertDialogDefaults.containerColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation
) {
    val fill = windowFill(containerColor)
    val wallpaper = rememberWallpaper() != null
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
        modifier = if (wallpaper) Modifier.clip(shape).background(fill).windowWallpaper() else Modifier,
        containerColor = if (wallpaper) Color.Transparent else fill
    )
}
