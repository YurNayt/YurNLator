package com.winlator.cmod.bench

import android.content.Context
import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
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
            Files.move(temporary, target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return "/home/xuser/.wine/drive_c/$FOLDER/$executable"
    }

    fun is64Bit(path: String) = path == X64_PATH
}
