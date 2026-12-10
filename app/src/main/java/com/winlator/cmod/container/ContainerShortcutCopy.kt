package com.winlator.cmod.container

import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.core.ExternalDrives
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes

/** Plans game imports without changing either container, then applies the confirmed plan in staging. */
object ContainerShortcutCopy {
    data class Folder(val relativePath: String, val size: Long)
    data class Entry(
        val filename: String,
        val recordId: String,
        val command: String,
        val executable: String,
        val folder: String?,
        val drive: Char?,
        val title: String = File(filename).nameWithoutExtension,
    ) {
        val selectionKey: String get() = "$recordId:$filename"
    }
    data class Plan(val sourceId: Int, val entries: List<Entry>, val folders: List<Folder>, val skipped: List<String>) {
        fun without(deselected: Set<String>): Plan {
            val chosen = entries.filter { it.selectionKey !in deselected }
            val chosenFolders = chosen.mapNotNull { it.folder }.toSet()
            return copy(entries = chosen, folders = folders.filter { it.relativePath in chosenFolders })
        }

        fun foldersToCopy(): List<Folder> {
            val roots = topFolders(entries.mapNotNull { it.folder }).toSet()
            return folders.filter { it.relativePath in roots }
        }
    }

    class NotEnoughSpace : IOException()
    class PlanChanged : IOException()

    fun preview(source: Container, checkCancelled: () -> Unit = {}): Plan {
        val driveC = driveC(source)
        val desktop = source.desktopDir
        if (!desktop.exists()) return Plan(source.id, emptyList(), emptyList(), emptyList())
        val files = desktop.listFiles { file -> file.name.endsWith(".desktop", ignoreCase = true) }
            ?: throw IOException("Cannot read the shortcut list")
        val candidates = ArrayList<Entry>()
        val skipped = ArrayList<String>()
        for (file in files.sortedBy { it.name }) {
            checkCancelled()
            val entry = eligible(source, file, driveC)
            if (entry == null) skipped += file.nameWithoutExtension else candidates += entry
        }

        val eligibleFolders = ArrayList<Folder>()
        val rejected = HashSet<String>()
        for (relative in candidates.mapNotNull { it.folder }.distinct().sorted()) {
            checkCancelled()
            try {
                val directory = safeChild(driveC, relative)
                val size = visitInstallation(directory, checkCancelled, {}) { _, _ -> }
                eligibleFolders += Folder(relative, size)
            } catch (_: IOException) {
                rejected += relative
            }
        }
        val entries = candidates.filter { candidate ->
            val keep = candidate.folder == null || candidate.folder !in rejected
            if (!keep) skipped += File(candidate.filename).nameWithoutExtension
            keep
        }
        return Plan(source.id, entries, eligibleFolders, skipped)
    }

    /** Returns the names skipped since preview, as well as entries already shown as unavailable. */
    @JvmStatic
    @Throws(IOException::class, InterruptedException::class)
    fun transfer(source: Container, staged: Container, confirmed: Plan): List<String> {
        if (source.id != confirmed.sourceId || source.id == staged.id) throw PlanChanged()
        val live = preview(source, ::checkInterrupted)
        val sourceC = driveC(source)
        val targetC = driveC(staged)
        val skipped = confirmed.skipped.toMutableList()
        val byName = live.entries.associateBy { it.filename }
        val entries = confirmed.entries.filter { approved ->
            val unchanged = byName[approved.filename] == approved
            val available = unchanged && (approved.folder != null || sharedExecutableMatches(source, staged, approved))
            if (!available) skipped += File(approved.filename).nameWithoutExtension
            available
        }

        val checkedFolders = live.folders.associateBy { it.relativePath }
        val folders = confirmed.copy(entries = entries).foldersToCopy()
        if (entries.any { entry -> entry.folder != null && folders.none { contains(it.relativePath, entry.folder) } }) {
            throw PlanChanged()
        }
        if (folders.any { checkedFolders[it.relativePath] != it }) throw PlanChanged()

        var spaceLeft = staged.rootDir.usableSpace
        for (folder in folders) {
            if (folder.size > spaceLeft) throw NotEnoughSpace()
            spaceLeft -= folder.size
        }
        for (folder in folders) {
            val from = safeChild(sourceC, folder.relativePath)
            val to = safeChild(targetC, folder.relativePath)
            copyInstallation(from, to, folder.size, ::checkInterrupted)
        }

        if (entries.isNotEmpty()) {
            val relative = rawDriveC(staged).relativize(staged.desktopDir.toPath().toAbsolutePath().normalize()).toString()
            val desktop = safeChild(targetC, relative)
            if (Files.isSymbolicLink(staged.desktopDir.toPath())) throw IOException("Linked desktop directory")
            Files.createDirectories(desktop)
        }
        for (entry in entries) {
            checkInterrupted()
            val file = File(source.desktopDir, entry.filename)
            if (entry.folder == null &&
                (eligible(source, file, sourceC) != entry || !sharedExecutableMatches(source, staged, entry))
            ) {
                skipped += file.nameWithoutExtension
                continue
            }
            val shortcut = Shortcut(source, file)
            if (eligible(source, file, sourceC) != entry) throw PlanChanged()
            val replacement = entry.folder?.let {
                val executable = sourceC.relativize(Paths.get(entry.executable)).toString().replace(File.separatorChar, '/')
                val stagedExecutable = safeChild(targetC, executable)
                if (!Files.isRegularFile(stagedExecutable, NOFOLLOW_LINKS)) throw IOException("The copied game executable is missing")
                "C:/$executable"
            } ?: sharedReplacement(staged, entry)
            if (!shortcut.cloneToContainer(staged, replacement)) throw IOException("Cannot copy shortcut: ${entry.filename}")
            val copied = Shortcut(staged, File(staged.desktopDir, entry.filename))
            val expected = if (entry.folder == null) entry.executable
                else safeChild(targetC, requireNotNull(replacement).removePrefix("C:/")).toString()
            val copiedExecutable = GameFiles.readableExecutable(copied)
            val actual = copiedExecutable?.let {
                if (entry.folder == null) ExternalDrives.identity(it).toString() else it.canonicalPath
            }
            if (actual != expected) throw IOException("Invalid copied shortcut: ${entry.filename}")
        }
        return skipped.distinct()
    }

    private fun eligible(source: Container, file: File, driveC: Path): Entry? {
        if (!file.isFile || Files.isSymbolicLink(file.toPath())) return null
        val shortcut = Shortcut(source, file)
        if (shortcut.libraryRecordLocation() == null) return null
        val executable = GameFiles.readableExecutable(shortcut) ?: return null
        if (executable.extension.lowercase() !in listOf("exe", "bat", "cmd", "msi")) return null
        if (Files.isSymbolicLink(executable.toPath())) return null
        val rawPath = shortcut.path.trim().removePrefix("\"")
        val drive = rawPath.takeIf { it.length > 2 && it[1] == ':' }?.first()?.uppercaseChar()
        val resolved = executable.canonicalFile.toPath()
        val title = shortcut.desktopName.ifBlank { file.nameWithoutExtension }
        if (resolved.startsWith(driveC)) {
            val folder = GameFiles.folder(source, executable)?.toPath() ?: return null
            if (!folder.startsWith(driveC) || folder == driveC) return null
            val relative = driveC.relativize(folder).toString()
            return Entry(file.name, shortcut.recordId, shortcut.path, resolved.toString(), relative, null, title)
        }
        if (drive == 'C' || executable.absoluteFile.toPath().startsWith(rawDriveC(source)) ||
            resolved.startsWith(source.rootDir.canonicalFile.toPath())
        ) return null
        val identity = ExternalDrives.identity(executable)
        val bindings = driveBindings(source)
        // Z: is the Wine host-drive shortcut used for absolute Android paths. It cannot be
        // copied as Z: into another prefix: z: is prefix-specific. When it points at removable
        // storage, resolve it to the source container's mapped drive so the clone keeps a real
        // E:/F:/... binding to the same volume.
        val shared = if (drive == 'Z' && ExternalDrives.volumeRoot(executable) == null) {
            return Entry(file.name, shortcut.recordId, shortcut.path, identity.toString(), null, drive, title)
        } else {
            sharedDrive(drive?.takeUnless { it == 'Z' }, identity,
                bindings.mapValues { ExternalDrives.identity(it.value) }) ?: return null
        }
        return Entry(file.name, shortcut.recordId, shortcut.path, identity.toString(), null, shared, title)
    }

    private fun sharedExecutableMatches(source: Container, staged: Container, entry: Entry): Boolean {
        val desktop = File(source.desktopDir, entry.filename)
        if (entry.drive != 'Z') {
            val original = driveBindings(source)[entry.drive] ?: return false
            val target = driveBindings(staged)[entry.drive] ?: return false
            if (ExternalDrives.identity(original) != ExternalDrives.identity(target) ||
                ExternalDrives.readableDirectory(target) == null) return false
        }
        val resolved = GameFiles.readableExecutable(Shortcut(staged, desktop)) ?: return false
        return ExternalDrives.identity(resolved).toString() == entry.executable
    }

    private fun sharedReplacement(staged: Container, entry: Entry): String? {
        val drive = entry.drive ?: return null
        if (drive == 'Z') return null
        val bindings = driveBindings(staged)
        val configured = bindings[drive] ?: return null
        val readable = ExternalDrives.readableDirectory(configured) ?: return null
        if (readable != configured) {
            staged.drives = bindings.entries.joinToString("") { (letter, path) ->
                "$letter:${if (letter == drive) readable.path else path.path}"
            }
        }
        // Removable volumes may be visible through a different Android mount on the next launch.
        // A DOS path follows the selected drive mapping instead of the original host mount.
        if (ExternalDrives.volumeRoot(readable) == null) return null
        val relative = ExternalDrives.identity(readable).relativize(Paths.get(entry.executable))
        return "$drive:/${relative.toString().replace(File.separatorChar, '/')}"
    }

    private fun driveBindings(container: Container): Map<Char, File> =
        container.drivesIterator().mapNotNull { (letter, path) ->
            val drive = letter.singleOrNull()?.uppercaseChar() ?: return@mapNotNull null
            drive to File(path)
        }.toMap()

    internal fun sharedDrive(drive: Char?, executable: Path, bindings: Map<Char, Path>): Char? {
        val mapped = bindings.filterKeys { it in 'A'..'Y' && it != 'C' }
        if (drive != null) return drive.takeIf { mapped[it]?.let(executable::startsWith) == true }
        return mapped.entries.filter { executable.startsWith(it.value) }
            .maxByOrNull { it.value.nameCount }?.key
    }

    private fun rawDriveC(container: Container) = File(container.rootDir, ".wine/drive_c").toPath().toAbsolutePath().normalize()

    private fun driveC(container: Container): Path {
        val expected = container.rootDir.canonicalFile.toPath().resolve(".wine/drive_c")
        if (rawDriveC(container).toRealPath() != expected) throw IOException("Invalid C: drive")
        return expected
    }

    internal fun topFolders(folders: List<String>): List<String> =
        folders.distinct().sorted().filter { path -> folders.none { it != path && contains(it, path) } }

    private fun contains(parent: String, child: String): Boolean =
        parent == child || child.startsWith(parent + File.separator)

    /** Does not allow writes through a symlink already present in the new Wine template. */
    private fun safeChild(root: Path, relative: String): Path {
        val pieces = Paths.get(relative)
        val resolved = root.resolve(pieces).normalize()
        if (pieces.isAbsolute || resolved == root || !resolved.startsWith(root)) throw IOException("Invalid game path")
        var path = root
        for (piece in root.relativize(resolved)) {
            path = path.resolve(piece)
            if (Files.isSymbolicLink(path)) throw IOException("Linked game path")
        }
        return resolved
    }

    internal fun copyInstallation(from: Path, to: Path, approvedBytes: Long, checkCancelled: () -> Unit) {
        val buffer = ByteArray(128 * 1024)
        var copied = 0L
        visitInstallation(from, checkCancelled, { dir ->
            val relative = from.relativize(dir).toString()
            Files.createDirectories(if (relative.isEmpty()) to else safeChild(to, relative))
        }) { file, size ->
            if (approvedBytes - copied < size) throw PlanChanged()
            val modified = Files.getLastModifiedTime(file, NOFOLLOW_LINKS)
            val destination = safeChild(to, from.relativize(file).toString())
            Files.createDirectories(destination.parent)
            Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
                Files.newOutputStream(destination, CREATE_NEW, WRITE).use { output ->
                    var written = 0L
                    while (true) {
                        checkCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > size) throw PlanChanged()
                        output.write(buffer, 0, read)
                    }
                    if (written != size) throw PlanChanged()
                }
            }
            if (Files.size(file) != size || Files.getLastModifiedTime(file, NOFOLLOW_LINKS) != modified) {
                throw PlanChanged()
            }
            copied += size
        }
        if (copied != approvedBytes) throw PlanChanged()
    }

    private fun visitInstallation(
        root: Path,
        checkCancelled: () -> Unit,
        visitDirectory: (Path) -> Unit,
        visitFile: (Path, Long) -> Unit
    ): Long {
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw IOException("The installation directory is missing")
        var size = 0L
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                checkCancelled()
                if (dir.fileName.toString().lowercase() in listOf(".wine", "dosdevices")) throw IOException("Invalid game directory")
                visitDirectory(dir)
                return CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                checkCancelled()
                if (!attrs.isRegularFile || file.fileName.toString().lowercase() in listOf("user.reg", "userdef.reg", "system.reg")) {
                    throw IOException("Unsupported file in game folder")
                }
                size = Math.addExact(size, attrs.size())
                visitFile(file, attrs.size())
                return CONTINUE
            }
        })
        return size
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Game copy cancelled")
    }
}
