package com.winlator.cmod.bench

import android.content.Context
import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import com.winlator.cmod.core.GpuProfileManager
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object AioGraphicsTest {
    const val TITLE = "Bannerlator cube"
    const val GAME_TYPE = "aio"
    const val X86_PATH = "aio:x86"
    const val X64_PATH = "aio:x64"
    private const val VERSION = "2.3.1"
    private const val FOLDER = "aio-graphics-test-$VERSION"

    fun install(context: Context, container: Container, x64: Boolean): String {
        val folder = File(container.getRootDir(), ".wine/drive_c/$FOLDER")
        val executable = "AIO-Graphics-Test-${if (x64) 64 else 32}bit.exe"
        val target = File(folder, executable)
        val temporary = Files.createTempFile(Files.createDirectories(folder.toPath()), "aio-", ".tmp")
        try {
            context.assets.open("aio-graphics-test/$executable").use {
                Files.copy(it, temporary, REPLACE_EXISTING)
            }
            if (Files.size(temporary) == 0L) throw IOException("Empty AIO Graphics Test executable")
            setFooter(temporary.toFile(), x64, GpuProfileManager.detect(context).renderer)
            Files.move(temporary, target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return "/home/xuser/.wine/drive_c/$FOLDER/$executable"
    }

    // AIO 2.3.1 shell_imgui.cpp hardcodes the example GPU in its footer. Only edit
    // the installed copy, and only if the entire surrounding string table matches.
    internal fun setFooter(file: File, x64: Boolean, renderer: String) {
        val offset = if (x64) 2014727L else 2056451L
        val prefix = "Translation path\u0000GPU\u0000"
        val expected = (prefix + "Adreno 750\u0000##drun\u0000").toByteArray(Charsets.US_ASCII)
        RandomAccessFile(file, "rw").use { out ->
            if (out.length() < offset + expected.size) return
            out.seek(offset - prefix.length)
            val actual = ByteArray(expected.size)
            out.readFully(actual)
            if (!actual.contentEquals(expected)) return
            out.seek(offset)
            out.write(cubeGpuLabel(renderer).toByteArray(Charsets.US_ASCII).copyOf(10))
        }
    }

    fun is64Bit(path: String) = path == X64_PATH
}
