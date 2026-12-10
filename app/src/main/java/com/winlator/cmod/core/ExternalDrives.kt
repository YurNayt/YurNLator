package com.winlator.cmod.core

import android.util.Log
import com.winlator.cmod.container.Container
import java.io.File
import java.nio.file.Path
import java.util.Locale

/**
 * Games on a memory card or USB drive: Wine reaches a file only through a drive of the container.
 * A game added from a card (or moved to another container) whose container had no drive for that
 * card failed with "path not found". [ensureMapped] gives the card a free letter (E..Y) when no
 * drive covers it, or points a drive that names the same card by its other path (/storage/X vs
 * /mnt/media_rw/X) at the path the game uses.
 */
object ExternalDrives {
    private const val TAG = "ExternalDrives"

    private fun norm(p: String) = p.trimEnd('/').ifEmpty { "/" }

    /** "/storage/88F8-5DB7" or "/mnt/media_rw/88F8-5DB7" for a file on a removable volume, else null. */
    @JvmStatic
    fun volumeRoot(file: File): File? {
        val path = norm(file.absolutePath)
        for (base in listOf("/storage/", "/mnt/media_rw/")) {
            if (!path.startsWith(base)) continue
            val volume = path.substring(base.length).substringBefore('/')
            if (volume.isEmpty() || volume == "emulated" || volume == "self") return null
            return File(base + volume)
        }
        return null
    }

    internal fun mountPaths(file: File): List<File> {
        val root = volumeRoot(file) ?: return listOf(file)
        val otherBase = if (root.parent == "/storage") "/mnt/media_rw" else "/storage"
        val relative = root.toPath().relativize(file.absoluteFile.toPath()).toString()
        return listOf(file, File(File(otherBase, root.name), relative))
    }

    @JvmStatic
    fun readableDirectory(file: File): File? = mountPaths(file).firstOrNull { it.isDirectory && it.canRead() }

    /** Rebinds removable drives to the currently readable Android mount before Wine creates z: links. */
    @JvmStatic
    fun refreshMappings(container: Container): Boolean {
        var changed = false
        val mappings = container.drivesIterator().mapNotNull { drive ->
            val letter = drive[0]?.uppercase(Locale.ROOT)?.firstOrNull() ?: return@mapNotNull null
            val configured = drive[1]?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val root = File(configured)
            val readable = if (volumeRoot(root) != null) readableDirectory(root) else null
            val selected = readable ?: root
            if (readable != null && readable.absoluteFile.toPath().normalize() != root.absoluteFile.toPath().normalize()) {
                changed = true
            }
            letter to selected.path
        }
        if (changed) {
            container.drives = mappings.joinToString("") { (letter, path) -> "$letter:$path" }
            container.saveData()
            WineUtils.createDosdevicesSymlinks(container)
        }
        return mappings.all { (_, path) ->
            val root = File(path)
            volumeRoot(root) == null || readableDirectory(root) != null
        }
    }

    /** A comparison path. Either Android mount path for a volume denotes the same files. */
    internal fun identity(file: File): Path {
        val canonical = GameFiles.canonical(file)
        val mounted = if (volumeRoot(canonical) != null) canonical else file
        val root = volumeRoot(mounted) ?: return canonical.toPath()
        val relative = root.toPath().relativize(mounted.absoluteFile.toPath())
        return File("/storage", root.name).toPath().resolve(relative).normalize()
    }

    /** True when [file] is (now) on one of [container]'s drives; false when no letter is free. */
    @JvmStatic
    fun ensureMapped(container: Container, file: File): Boolean {
        val path = norm(file.absolutePath)
        val driveC = norm(File(container.rootDir, ".wine/drive_c").absolutePath)
        if (path == driveC || path.startsWith("$driveC/")) return true
        val volume = volumeRoot(file) ?: return true
        val volumeName = volume.name
        val used = HashSet<Char>()
        val drives = ArrayList<Pair<Char, String>>()
        for (d in container.drivesIterator()) {
            val letter = d[0]?.trim()?.uppercase(Locale.ROOT)?.firstOrNull() ?: continue
            val target = d[1]?.let { norm(it) } ?: continue
            drives += letter to target
            used += letter
        }
        if (drives.any { (_, t) -> path == t || path.startsWith("$t/") }) return true

        // A drive already on this card under its other path: point it at the path the game uses.
        val sameCard = drives.firstOrNull { (_, t) -> volumeRoot(File(t))?.name == volumeName }
        val letter = sameCard?.first ?: ('E'..'Y').firstOrNull { it !in used && it != 'Z' } ?: return false
        val rebuilt = StringBuilder()
        for ((l, t) in drives) if (l != letter) rebuilt.append(l).append(':').append(t)
        rebuilt.append(letter).append(':').append(norm(volume.absolutePath))
        container.drives = rebuilt.toString()
        container.saveData()
        WineUtils.createDosdevicesSymlinks(container)
        Log.i(TAG, "${container.name}: $letter: -> ${volume.absolutePath} for $path")
        return true
    }

    /** For a library entry about to start: its program's path as written in the entry. */
    @JvmStatic
    fun ensureMappedFor(container: Container, shortcutPath: String?): Boolean {
        val p = shortcutPath?.trim()?.trim('"')?.trim() ?: return true
        refreshMappings(container)
        if (p.startsWith("/")) return ensureMapped(container, File(p))

        // A removable volume can be exposed through /storage/<UUID> on one launch and
        // /mnt/media_rw/<UUID> on another. Repair the mapped host path before Wine starts,
        // because GameFiles can resolve both aliases for preview but Wine's dosdevices link
        // uses only the configured one.
        if (p.length >= 3 && p[1] == ':' && p[0].isLetter()) {
            val letter = p[0].uppercaseChar().toString()
            val configured = container.drivesIterator().firstOrNull {
                it[0]?.equals(letter, ignoreCase = true) == true
            }?.getOrNull(1)?.takeIf(String::isNotBlank)?.let(::File) ?: return true
            if (volumeRoot(configured) == null) return true
            val readable = readableDirectory(configured) ?: return false
            if (readable.absoluteFile.toPath().normalize() != configured.absoluteFile.toPath().normalize()) {
                val mappings = container.drivesIterator().mapNotNull { drive ->
                    val l = drive[0]?.uppercase(Locale.ROOT)?.firstOrNull() ?: return@mapNotNull null
                    val path = drive[1]?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    l to if (l == letter[0]) readable.path else path
                }
                container.drives = mappings.joinToString("") { (l, path) -> "$l:$path" }
                container.saveData()
                WineUtils.createDosdevicesSymlinks(container)
            }
        }
        return true
    }
}
