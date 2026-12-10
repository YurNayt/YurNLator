package com.winlator.cmod.ui.library

import android.content.Context
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.session.RecordPlaytime
import com.winlator.cmod.store.GameMetadata
import com.winlator.cmod.ui.uiStr
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * What the game page shows as tiles: time played, launches, last launch (session/Playtime), the
 * game folder's size and the store it came from. Layout after Winlator Ludashi 5.0's game page
 * (itself after teldommm/WinLite).
 */
data class GameStats(
    val playtimeMillis: Long = 0L,
    val playCount: Int = 0,
    val lastPlayedMillis: Long = 0L,
    val sizeText: String? = null,
    /** "steam", "epic" or "". */
    val store: String = "",
)

object GameStatsLoader {
    /** Cheap part (preferences): off the main thread. */
    fun load(context: Context, shortcut: Shortcut): GameStats {
        val playtime = RecordPlaytime.read(context, shortcut)
        return GameStats(
            playtimeMillis = playtime.millis,
            playCount = playtime.launches,
            lastPlayedMillis = playtime.lastPlayed,
            store = com.winlator.cmod.store.StoreOrigin.of(shortcut),
        )
    }

    /** Sums the files inside the actual installation directory, without following symbolic links. */
    suspend fun size(context: Context, shortcut: Shortcut): String? {
        val scan = coroutineContext
        var total = 0L
        return try {
            val root = GameMetadata.directory(context, shortcut) ?: return null
            Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    scan.ensureActive()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    scan.ensureActive()
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }
            })
            StringUtils.formatBytes(total)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}

internal fun formatPlaytime(ms: Long): String {
    val minutes = (ms / 60000L).coerceAtLeast(1L)
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> uiStr(R.string.l_gd_hm, h.toInt(), m.toInt())
        h > 0 -> uiStr(R.string.l_gd_h, h.toInt())
        else -> uiStr(R.string.l_gd_m, m.toInt())
    }
}

internal fun formatLastPlayed(ms: Long): String {
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val played = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    return SimpleDateFormat(if (played == year) "d MMM" else "d MMM yyyy", Locale.getDefault()).format(Date(ms))
}
