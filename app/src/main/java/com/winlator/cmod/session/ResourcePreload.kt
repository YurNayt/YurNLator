package com.winlator.cmod.session

import android.app.Activity
import android.app.ActivityManager
import android.os.SystemClock
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import java.io.File
import java.util.function.Consumer

/** Read existing files into the OS page cache on the container preparation thread. */
object ResourcePreload {
    @JvmStatic fun run(activity: Activity, container: Container, shortcut: Shortcut?, wine: String?, root: File, log: Consumer<String>) {
        val mode = shortcut?.getExtra("preload")?.takeIf { it.isNotBlank() } ?: container.getExtra("preload", "off")
        if (mode == "off") return
        try {
            val mem = ActivityManager.MemoryInfo()
            (activity.getSystemService(ActivityManager::class.java) ?: return).getMemoryInfo(mem)
            val free = (mem.availMem - mem.threshold) / 1048576
            if (mem.lowMemory || free < 192) return
            val limit = when (mode) {
                "light" -> 24
                "extended" -> 96
                "auto" -> if (free >= 1536) 96 else 24
                else -> return
            }
            val start = SystemClock.elapsedRealtime()
            val sys = File(container.rootDir, ".wine/drive_c/windows/system32")
            val runtime = wine?.takeIf { it.isNotBlank() }?.let { File(it) } ?: File(root, "opt/wine")
            val game = LaunchConfig.exeFile(shortcut?.path)
            val files = sequence<File> {
                for (name in listOf("libarm64ecfex.dll", "cross86-wow64.dll", "libwow64fex.dll"))
                    yield(File(sys, name))
                for (name in listOf("libarm64ecfex.so", "libwow64fex.so"))
                    yield(File(root, "usr/lib/wine/aarch64-unix/$name"))
                yield(File(root, "usr/bin/box64"))
                for (name in listOf("dxgi.dll", "d3d11.dll", "d3d12.dll", "d3d9.dll", "ntdll.dll", "kernelbase.dll"))
                    yield(File(sys, name))
                for (path in listOf("bin/wine", "bin/wineserver", "lib/wine/aarch64-unix/ntdll.so", "lib/wine/x86_64-unix/ntdll.so"))
                    yield(File(runtime, path))
                if (limit > 24 && game != null) {
                    yield(game)
                    val dir = game.parentFile ?: return@sequence
                    val nearby = java.nio.file.Files.newDirectoryStream(dir.toPath()).use { entries ->
                        entries.asSequence().take(256).map { it.toFile() }
                            .filter { it.extension.lowercase() in listOf("cache", "dxvk-cache", "dll") }
                            .sortedBy { it.extension.equals("dll", true) }.toList()
                    }
                    yieldAll(nearby)
                }
            }
            val buffer = ByteArray(65536)
            var bytes = 0
            fun active() = !activity.isFinishing && !Thread.currentThread().isInterrupted &&
                bytes < limit * 1048576 && SystemClock.elapsedRealtime() - start < 900
            for (file in files) {
                if (!active()) break
                if (!file.isFile) continue
                try {
                    file.inputStream().use { stream ->
                        var left = (if (limit > 24) 12 else 3) * 1048576
                        while (active() && left > 0) {
                            val n = stream.read(buffer, 0, minOf(buffer.size, left, limit * 1048576 - bytes))
                            if (n <= 0) break
                            bytes += n
                            left -= n
                        }
                    }
                } catch (_: java.io.IOException) { /* Optional, launch normally. */ }
            }
            log.accept("[Preload] $mode: ${bytes / 1024} KiB, ${SystemClock.elapsedRealtime() - start} ms")
        } catch (e: Exception) {
            android.util.Log.w("ResourcePreload", "Skipped optional preload", e)
        }
    }
}
