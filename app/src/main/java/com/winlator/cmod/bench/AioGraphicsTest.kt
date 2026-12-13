package com.winlator.cmod.bench

import android.content.Context
import android.content.Intent
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object AioGraphicsTest {
    const val TITLE = "AIO Graphics Test"
    private const val VERSION = "2.3.1"
    private const val FOLDER = "aio-graphics-test-$VERSION"

    fun prepare(context: Context, container: Container, dx12: Boolean, x64: Boolean): Intent {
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

        val shortcut = File(Bench.dir(context), "aio-graphics-test.desktop")
        val api = if (dx12) "dx12" else "dx11"
        shortcut.writeText(buildString {
            appendLine("[Desktop Entry]")
            appendLine("Name=$TITLE")
            appendLine("Exec=env WINEPREFIX=\"/home/xuser/.wine\" wine \"/home/xuser/.wine/drive_c/$FOLDER/$executable\"")
            appendLine("Type=Application")
            appendLine("container_id:${container.id}")
            appendLine()
            appendLine("[Extra Data]")
            appendLine("execArgs=--cube $api --bench 30")
            appendLine("hudMode=0")
        })
        return Intent(context, XServerDisplayActivity::class.java)
            .putExtra("container_id", container.id)
            .putExtra("shortcut_path", shortcut.path)
            .putExtra("shortcut_name", TITLE)
    }
}
