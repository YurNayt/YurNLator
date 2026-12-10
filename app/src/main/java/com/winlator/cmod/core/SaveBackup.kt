package com.winlator.cmod.core

import android.os.Environment
import android.util.Log
import com.winlator.cmod.container.Container
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.Deflater

/**
 * Copies of a container's game saves outside the app: Download/YurNLator/Saves/<container>/ (drive
 * D: in Windows), so they survive a Proton switch, removing the container, another APK variant
 * (each one is its own app with its own containers) or uninstalling.
 *
 * Saved: the Windows user's data folders (Documents incl. My Games, Saved Games, AppData Roaming /
 * Local / LocalLow, Public Documents), without caches (shader / browser caches, temp files, crash
 * dumps) and files over [MAX_FILE]. Symlinks are never followed (a linked folder could be the whole
 * phone storage). A backup equal to the newest one is skipped; the newest [KEEP] stay.
 */
object SaveBackup {
    private const val TAG = "SaveBackup"
    private const val KEEP = 5
    private const val MAX_FILE = 256L * 1024 * 1024
    private const val STAMP = "yyyy-MM-dd_HH-mm-ss"

    /** Folders under drive_c/users/<user>/ that hold saves. */
    private val USER_FOLDERS = listOf("Documents", "Saved Games", "AppData/Roaming", "AppData/Local", "AppData/LocalLow")

    /** Folder names left out anywhere (lower case). */
    private val SKIP_DIRS = setOf(
        "temp", "tmp", "cache", "caches", "cache2", "gpucache", "shadercache", "shader_cache", "shaders_cache",
        "d3dscache", "nvidia", "nvidia corporation", "amd", "crashdumps", "crashes", "crashreports", "inetcache",
        "webcache", "code cache", "dawncache", "grshadercache", "mesa_shader_cache", "dxvk-cache", "vkd3d-proton",
        "packages", "logs", "microsoft", "wine_gecko", "wine-mono", "fontconfig", ".cache",
    )
    private val SKIP_EXT = setOf("log", "dmp", "tmp", "dxvk-cache", "cache")
    private val REGISTRY_FILES = setOf("system.reg", "user.reg", "userdef.reg")

    enum class Reason(val tag: String) { SESSION("session"), PROTON("proton"), MANUAL("manual"), REMOVE("remove"), RESTORE("before-restore"), CLOUD("before-steam-cloud"), EPIC_CLOUD("before-epic-cloud") }

    data class Backup(val file: File, val date: Date, val reason: String) {
        val size: Long get() = file.length()
    }

    enum class BackupStatus { NO_FILES, UNCHANGED, CREATED, FAILED }
    data class BackupResult(val status: BackupStatus, val file: File? = null)
    enum class CopyStatus { NO_FILES, COPIED, NO_SPACE }

    /** Download/YurNLator/Saves. */
    @JvmStatic
    fun root(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "YurNLator/Saves")

    private fun safe(s: String) = s.replace(Regex("[^\\p{L}\\p{N}._ -]+"), "_").trim().ifEmpty { "container" }

    /** One folder per container: "<name> (<id>)". */
    @JvmStatic
    fun dirFor(container: Container): File = File(root(), "${safe(container.name)} (${container.id})")

    private fun usersDir(container: Container) = File(container.rootDir, ".wine/drive_c/users")

    /** Every save file of the container: (path inside the zip, file). */
    private fun collect(container: Container, strict: Boolean = false): List<Pair<String, File>> {
        val users = usersDir(container)
        if (strict && users.canonicalFile != File(container.rootDir.canonicalFile, ".wine/drive_c/users")) {
            throw IOException("The saves directory is outside the source prefix")
        }
        fun children(dir: File): Array<out File> {
            val entries = dir.listFiles()
            if (entries == null && strict) throw IOException("Cannot read saves directory: ${dir.name}")
            return entries.orEmpty()
        }
        val out = ArrayList<Pair<String, File>>()
        val roots = ArrayList<Pair<String, File>>()
        if (!users.exists()) return out
        children(users).forEach { u ->
            if (!u.isDirectory || Files.isSymbolicLink(u.toPath())) return@forEach
            if (u.name.equals("Public", true)) roots += "Public/Documents" to File(u, "Documents")
            else USER_FOLDERS.forEach { f -> roots += "${u.name}/$f" to File(u, f) }
        }
        fun walk(prefix: String, dir: File) {
            if (!dir.isDirectory || Files.isSymbolicLink(dir.toPath())) return
            if (strict && dir.canonicalFile != File(users.canonicalFile, prefix)) return
            children(dir).forEach { f ->
                if (strict) checkCopyInterrupted()
                if (Files.isSymbolicLink(f.toPath())) return@forEach
                val path = "$prefix/${f.name}"
                if (f.isDirectory) {
                    if (f.name.lowercase(Locale.ROOT) !in SKIP_DIRS) walk(path, f)
                } else if (f.isFile && (strict || f.length() <= MAX_FILE) &&
                    f.extension.lowercase(Locale.ROOT) !in SKIP_EXT &&
                    (!strict || f.name.lowercase(Locale.ROOT) !in REGISTRY_FILES)
                ) {
                    out += path to f
                }
            }
        }
        roots.forEach { (p, d) -> walk(p, d) }
        return out
    }

    /** What the files are now (to skip a backup equal to the last one). */
    private fun fingerprint(files: List<Pair<String, File>>): String =
        files.sortedBy { it.first }.joinToString("\n") { (p, f) -> "$p|${f.length()}|${f.lastModified() / 1000}" }.hashCode().toString(16)

    /** The container's backups, newest first. */
    @JvmStatic
    fun list(container: Container): List<Backup> {
        val fmt = SimpleDateFormat(STAMP, Locale.US)
        return dirFor(container).listFiles { f -> f.isFile && f.name.endsWith(".zip") }.orEmpty().mapNotNull { f ->
            val stamp = f.name.take(STAMP.length)
            val date = runCatching { fmt.parse(stamp) }.getOrNull() ?: return@mapNotNull null
            Backup(f, date, f.name.removeSuffix(".zip").drop(STAMP.length).trim('_'))
        }.sortedByDescending { it.date }
    }

    /**
     * Backs up the container's saves (blocking: call off the main thread). Null when there was
     * nothing to save, the saves didn't change since the newest backup, or writing failed.
     */
    @JvmStatic
    fun backup(container: Container, reason: Reason): File? =
        backupResult(container, reason).takeIf { it.status == BackupStatus.CREATED }?.file

    @JvmStatic
    @Synchronized
    fun backupResult(container: Container, reason: Reason): BackupResult {
        val started = System.nanoTime()
        var outcome = "failed"
        var stage = "collect_files_and_fingerprint"
        var errorType: String? = null
        var partial: File? = null
        try {
            val (files, print) = timedStage(container.id, stage) {
                val collected = collect(container)
                collected to fingerprint(collected)
            }
            if (files.isEmpty()) {
                outcome = "skipped_no_files"
                return BackupResult(BackupStatus.NO_FILES)
            }
            val dir = dirFor(container).apply { mkdirs() }
            val printFile = File(dir, ".last")
            val latest = list(container).firstOrNull()
            if (reason != Reason.MANUAL && printFile.isFile && printFile.readText() == print && latest != null) {
                outcome = "skipped_unchanged"
                return BackupResult(BackupStatus.UNCHANGED, latest.file)
            }

            val name = SimpleDateFormat(STAMP, Locale.US).format(Date()) + "_" + reason.tag + ".zip"
            val tmp = File(dir, "$name.part")
            partial = tmp
            stage = "create_zip"
            val zipSize = timedStage(container.id, stage) {
                ZipOutputStream(FileOutputStream(tmp).buffered()).use { zip ->
                    val buf = ByteArray(64 * 1024)
                    for ((path, file) in files) {
                        val entry = ZipEntry(path).apply { time = file.lastModified() }
                        timedEntry(container.id) {
                            FileInputStream(file).use { input ->
                                zip.putNextEntry(entry)
                                while (true) { val n = input.read(buf); if (n < 0) break; zip.write(buf, 0, n) }
                                zip.closeEntry()
                            }
                        }
                    }
                }
                tmp.length()
            }
            val out = File(dir, name)
            stage = "publish_zip"
            val publishStarted = System.nanoTime()
            val published = tmp.renameTo(out)
            Log.i(TAG, "containerId=${container.id} stage=publish_zip duration_ms=${elapsedMs(publishStarted)} " +
                    "result=${if (published) "ok" else "failed"}" + (if (published) "" else " error=rename_failed"))
            if (!published) {
                tmp.delete()
                outcome = "failed"
                errorType = "rename_failed"
                return BackupResult(BackupStatus.FAILED)
            }
            stage = "write_fingerprint"
            timedStage(container.id, stage) { printFile.writeText(print) }
            list(container).drop(KEEP).forEach { it.file.delete() }
            Log.i(TAG, "containerId=${container.id} stage=backup_archive files=${files.size} size_bytes=$zipSize result=ok")
            outcome = "ok"
            return BackupResult(BackupStatus.CREATED, out)
        } catch (e: Exception) {
            errorType = e.javaClass.simpleName
            Log.w(TAG, "containerId=${container.id} stage=$stage result=failed error=$errorType")
            return BackupResult(BackupStatus.FAILED)
        } finally {
            partial?.delete()
            Log.i(TAG, "containerId=${container.id} stage=backup_total duration_ms=${elapsedMs(started)} " +
                    "result=$outcome" + (errorType?.let { " error=$it" } ?: ""))
        }
    }

    /** Transfers a private archive into an unpublished prefix. Caller owns the staging directory. */
    @JvmStatic
    @Throws(IOException::class, InterruptedException::class)
    fun copyToFreshPrefix(source: Container, staged: Container): CopyStatus {
        checkCopyInterrupted()
        val files = collect(source, strict = true)
        if (files.isEmpty()) return CopyStatus.NO_FILES
        val sourceUsers = usersDir(source).canonicalFile
        val users = usersDir(staged).canonicalFile
        if (users != File(staged.rootDir.canonicalFile, ".wine/drive_c/users") || !users.isDirectory) {
            throw IOException("Invalid destination saves directory")
        }
        var spaceLeft = staged.rootDir.usableSpace
        for ((path, file) in files) {
            val overhead = 4096L + 8L * path.length
            val size = file.length()
            if (spaceLeft < overhead || size > (spaceLeft - overhead) / 2) return CopyStatus.NO_SPACE
            spaceLeft -= overhead + 2 * size
        }

        val archive = Files.createTempFile(staged.rootDir.toPath(), ".saves-", ".zip")
        try {
            ZipOutputStream(Files.newOutputStream(archive).buffered()).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                val buffer = ByteArray(64 * 1024)
                for ((path, file) in files) {
                    checkCopyInterrupted()
                    val target = File(users, path)
                    if (target.canonicalFile != target || file.canonicalFile != File(sourceUsers, path)) {
                        throw IOException("A save path changed during the copy")
                    }
                    val size = file.length()
                    val modified = file.lastModified()
                    zip.putNextEntry(ZipEntry(path).apply { time = modified })
                    val count = FileInputStream(file).use { copySaveBytes(it, zip, buffer) }
                    zip.closeEntry()
                    if (count != size || file.length() != size || file.lastModified() != modified) {
                        throw IOException("A save changed during the copy")
                    }
                }
            }
            val restored = restoreArchive(users, archive.toFile(), strict = true)
            if (restored != files.size) throw IOException("Some saves could not be restored")
            return CopyStatus.COPIED
        } finally {
            Files.deleteIfExists(archive)
        }
    }

    private fun checkCopyInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Save transfer cancelled")
    }

    private fun copySaveBytes(input: InputStream, output: OutputStream, buffer: ByteArray): Long {
        var bytes = 0L
        while (true) {
            checkCopyInterrupted()
            val count = input.read(buffer)
            if (count < 0) return bytes
            output.write(buffer, 0, count)
            bytes += count
        }
    }

    private inline fun <T> timedStage(containerId: Int, stage: String, block: () -> T): T {
        val started = System.nanoTime()
        var error: String? = null
        try {
            return block()
        } catch (e: Exception) {
            error = e.javaClass.simpleName
            throw e
        } finally {
            Log.i(TAG, "containerId=$containerId stage=$stage duration_ms=${elapsedMs(started)} " +
                    "result=${if (error == null) "ok" else "failed"}" + (error?.let { " error=$it" } ?: ""))
        }
    }

    private inline fun timedEntry(containerId: Int, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "containerId=$containerId stage=zip_entry result=failed error=${e.javaClass.simpleName}")
            throw e
        }
    }

    private fun elapsedMs(startedNanos: Long): Long =
        ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(0L)

    /** Background backup (after a game session, before removing a container…). */
    @JvmStatic
    fun backupAsync(container: Container, reason: Reason) {
        Thread({ backup(container, reason) }, "SaveBackup").apply { isDaemon = false; start() }
    }

    /**
     * Puts a backup's files back into the container (files that exist are overwritten, others
     * stay). The current saves are backed up first. Blocking. Returns the number of files restored.
     */
    @JvmStatic
    fun restore(container: Container, backup: Backup): Int {
        backup(container, Reason.RESTORE)
        return restoreArchive(usersDir(container).canonicalFile, backup.file)
    }

    private fun restoreArchive(users: File, archive: File, strict: Boolean = false): Int {
        var count = 0
        ZipInputStream(FileInputStream(archive).buffered()).use { zip ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val target = File(users, e.name).canonicalFile
                if (strict && target != File(users.canonicalFile, e.name)) throw IOException("Invalid save path")
                if (!target.path.startsWith(users.path + File.separator)) continue // stays inside drive_c/users
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { out ->
                    if (strict) copySaveBytes(zip, out, buf)
                    else while (true) { val n = zip.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                }
                if (e.time > 0) target.setLastModified(e.time)
                count++
            }
        }
        return count
    }
}
