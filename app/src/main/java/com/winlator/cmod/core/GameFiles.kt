package com.winlator.cmod.core

import android.os.Environment
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import java.io.File
import java.io.IOException
import java.util.Locale

/** Maps a shortcut to its executable and, when identifiable, the game's own directory. */
object GameFiles {
    private val programEnd = Regex("""\.(exe|bat|cmd|msi)(?=\s)""", RegexOption.IGNORE_CASE)
    private val binaryFolders = setOf(
        "bin", "bin32", "bin64", "binaries", "binary", "win32", "win64", "x86", "x64", "x86_64",
        "amd64", "shipping", "retail", "release", "system", "exe", "launcher", "redist", "engine"
    )
    private val sharedFolders = setOf(
        "", "drive_c", "windows", "program files", "program files (x86)", "programdata", "users",
        "games", "gog games", "epic games", "steamapps", "steam", "epic", "common", "download",
        "downloads", "documents", "yurnlator", "storage", "emulated"
    )

    @JvmStatic
    fun executable(shortcut: Shortcut): File? = executable(shortcut, File::isFile)

    internal fun readableExecutable(shortcut: Shortcut): File? =
        executable(shortcut) { it.isFile && it.canRead() }

    private fun executable(shortcut: Shortcut, accept: (File) -> Boolean): File? {
        val raw = shortcut.path.trim()
        val paths = if (raw.startsWith('"')) sequenceOf(raw.drop(1).substringBefore('"'))
                    else sequenceOf(raw) + programEnd.findAll(raw).map { raw.substring(0, it.range.last + 1) }
        return paths.firstNotNullOfOrNull { resolvePath(shortcut.container, it, accept) }
    }

    private fun resolvePath(container: Container, path: String, accept: (File) -> Boolean): File? {
        if (path.startsWith('/')) return ExternalDrives.mountPaths(File(path)).firstOrNull(accept)
        if (path.length < 3 || path[1] != ':') return null
        val drive = path[0].uppercaseChar()
        val root = when (drive) {
            'C' -> File(container.rootDir, ".wine/drive_c")
            'Z' -> File("/")
            else -> container.drivesIterator().firstOrNull { it[0]?.equals(drive.toString(), true) == true }
                ?.getOrNull(1)?.let(::File)
        }
        val parts = path.substring(2).replace('\\', '/').split('/').filter(String::isNotEmpty)
        val roots = if (drive == 'D') listOfNotNull(root,
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStorageDirectory()) else listOfNotNull(root)
        return roots.flatMap(ExternalDrives::mountPaths).firstNotNullOfOrNull { folder ->
            // Windows paths are case insensitive even when their mapped Android directories aren't.
            val candidate = parts.fold(folder) { dir, part ->
                val exact = File(dir, part)
                if (exact.exists()) exact else dir.listFiles()?.firstOrNull { it.name.equals(part, true) } ?: exact
            }
            if (drive == 'Z') ExternalDrives.mountPaths(candidate).firstOrNull(accept) else candidate.takeIf(accept)
        }
    }

    fun folder(container: Container, exe: File): File? {
        val driveC = File(container.rootDir, ".wine/drive_c")
        val path = canonical(exe).toPath()
        if (path.startsWith(canonical(File(driveC, "windows")).toPath())) return null
        var dir = path.toFile().parentFile ?: return null
        while (dir.name.lowercase(Locale.ROOT) in binaryFolders) dir = dir.parentFile ?: return null

        // Cooked Unreal games can put Project/Binaries/Win64 under the root beside Engine.
        val parent = dir.parentFile
        if (parent != null && File(dir, "Binaries").isDirectory && File(parent, "Engine").isDirectory) dir = parent

        if (dir.name.lowercase(Locale.ROOT) in sharedFolders) return null
        val roots = listOf(driveC, Environment.getExternalStorageDirectory(), container.rootDir) +
            container.drivesIterator().mapNotNull { it.getOrNull(1)?.takeIf(String::isNotBlank)?.let(::File) }
        return dir.takeIf {
            it.isDirectory && it != ExternalDrives.volumeRoot(it) &&
                roots.flatMap(ExternalDrives::mountPaths).none { root -> canonical(root) == dir }
        }
    }

    internal fun canonical(file: File): File = try {
        file.canonicalFile
    } catch (_: IOException) {
        file.absoluteFile
    }
}
