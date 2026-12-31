package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.theme.LocalWallpaperVisible
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.store.ShortcutArtwork
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal data class LandscapeArtworkImage(val path: String, val width: Int, val height: Int) {
    private val landscape get() = width > height

    companion object {
        fun best(images: List<LandscapeArtworkImage>, viewportWidth: Int, viewportHeight: Int): LandscapeArtworkImage? {
            if (viewportWidth <= 0 || viewportHeight <= 0) return null
            val usable = images.filter { it.width > 0 && it.height > 0 }
            val candidates = usable.filter { it.landscape }.ifEmpty { usable }
            val viewportRatio = viewportWidth.toDouble() / viewportHeight
            return candidates.minByOrNull { image ->
                val ratio = image.width.toDouble() / image.height
                val croppedFraction = 1.0 - minOf(ratio / viewportRatio, viewportRatio / ratio)
                val resolution = minOf(1.0, image.width.toDouble() / viewportWidth, image.height.toDouble() / viewportHeight)
                // Nearby aspect ratios can trade a little extra cropping for a sharper image.
                croppedFraction + .15 * (1.0 - resolution)
            }
        }
    }
}

@Composable
internal fun landscapeDetailArtwork(shortcut: Shortcut?, viewportWidth: Int, viewportHeight: Int): String? {
    val context = LocalContext.current.applicationContext
    val candidates by key(context, shortcut) {
        produceState(emptyList<LandscapeArtworkImage>()) {
            val current = shortcut ?: return@produceState
            val wide = listOf(
                ShortcutArtwork.Kind.DETAIL_BANNER,
                ShortcutArtwork.Kind.DETAIL_CAPSULE,
                ShortcutArtwork.Kind.BANNER
            )
            val cover = ShortcutArtwork.Kind.COVER

            val cached = (wide + cover).associateWith { kind ->
                ShortcutArtwork.cached(context, current, kind)?.readArtworkBounds()
            }
            value = cached.values.filterNotNull()
            coroutineScope {
                wide.filter { cached[it] == null }.forEach { kind ->
                    launch {
                        requestArtwork(context, current, kind)?.readArtworkBounds()?.let { value = value + it }
                    }
                }
            }
            if (value.isEmpty()) {
                requestArtwork(context, current, cover)?.readArtworkBounds()?.let { value = listOf(it) }
            }
        }
    }
    return LandscapeArtworkImage.best(candidates, viewportWidth, viewportHeight)?.path
}

@Composable
internal fun landscapeArtworkFromPaths(paths: List<String>, viewportWidth: Int, viewportHeight: Int): String? {
    val candidates by key(paths) {
        // Reuse a decoded background on the first frame when returning to the library.
        val cached = remember(paths) {
            paths.mapNotNull { path ->
                ArtworkCache.get(path, 2048)?.let { LandscapeArtworkImage(path, it.width, it.height) }
            }
        }
        produceState(cached) {
            if (cached.size < paths.size) value = paths.mapNotNull { File(it).readArtworkBounds() }
        }
    }
    return LandscapeArtworkImage.best(candidates, viewportWidth, viewportHeight)?.path
}

@Composable
internal fun BoxScope.LandscapeArtworkBackdrop(path: String?, fallback: Bitmap?) {
    if (!LocalWallpaperVisible.current) {
        Box(Modifier.matchParentSize().background(Color(0xFF101218)))
        ArtworkCompat(
            path, fallback, Modifier.matchParentSize(),
            contentScale = if (path == null) ContentScale.Fit else ContentScale.Crop,
            alignment = Alignment.TopCenter, maxSide = 2048
        )
    }
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(
        listOf(Color.Black.copy(.58f), Color.Black.copy(.12f), Color.Black.copy(.74f))
    )))
}

private suspend fun requestArtwork(context: Context, shortcut: Shortcut, kind: ShortcutArtwork.Kind): File? =
    suspendCancellableCoroutine { continuation ->
        ShortcutArtwork.request(context, shortcut, kind) { file ->
            if (continuation.isActive) continuation.resume(file)
        }
    }

private suspend fun File.readArtworkBounds(): LandscapeArtworkImage? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth > 0 && bounds.outHeight > 0) LandscapeArtworkImage(path, bounds.outWidth, bounds.outHeight)
    else null
}
