package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.CRC32

/** A game-local UnhobbleX 0.0.1 install. Never modifies the Wine prefix or the game's profile. */
internal object UnhobbleX {
    const val MSI = "PhysX_9.10.0513_SystemSoftware.msi"
    private const val LOADER = "PhysXLoader.dll"
    private const val THREADS = "physx_par.txt"
    private const val STATE = ".yurn-unhobblex"
    private const val PIN = "UnhobbleX_PhysX"
    private const val SHA = "96002cad648f0dc7ff82ba2f22104d1df9c4eac2bec7f1321f79190da6653a14"
    private val cuda = Regex("""(?i)((?:physx)?cudart[a-z0-9_]*\.dll)\..+""")

    enum class Game(val exe: String, val size: Long, val crc: Long) {
        MAFIA("mafia2.exe", 3032416, 0xB25965F1L),
        BORDERLANDS("Borderlands2.exe", 4318208, 0x986310DDL),
        METRO("MetroLL.exe", 3421504, 0x31808860L),
        BATMAN("BatmanAC.exe", 3569000, 0x0048B81FL);

        fun matches(file: File): Boolean = file.isFile && !Files.isSymbolicLink(file.toPath()) &&
            file.length() == size && CRC32().apply { update(file.readBytes()) }.value == crc
    }

    enum class Problem { CORE, MSI_MISSING, CONFLICT, IO }
    class Failure(val problem: Problem) : IOException(problem.name)
    private fun conflict(): Nothing = throw Failure(Problem.CONFLICT)
    private fun File.child(name: String): File {
        val matches = listFiles()?.filter { it.name.equals(name, true) }.orEmpty()
        if (matches.size > 1) conflict()
        val f = matches.firstOrNull() ?: File(this, name)
        if (Files.isSymbolicLink(f.toPath())) conflict()
        return f
    }

    fun target(exe: File?): File? {
        if (exe == null || !exe.isFile) return null
        if (Game.values().any { it.exe.equals(exe.name, true) }) return exe
        if (exe.name.equals("launcher.exe", true) || exe.name.equals("mafia2launcher.exe", true))
            return exe.parentFile?.child("pc")?.child("mafia2.exe")?.takeIf { it.isFile }
        return null
    }

    private fun File.sha(): String {
        if (!isFile || length() > 64L * 1024 * 1024) conflict()
        val md = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { stream ->
            val buf = ByteArray(65536)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun File.atomicWrite(bytes: ByteArray) {
        val tmp = File.createTempFile("ux-", ".tmp", parentFile)
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(this)) throw Failure(Problem.IO)
        } finally { tmp.delete() }
    }

    /** null is off, zero is automatic. A journal without a complete install can still be removed. */
    data class Status(val threads: Int? = null, val recovery: Boolean = false, val worked: Boolean = false)

    @Synchronized fun status(exe: File): Status {
        val dir = requireNotNull(exe.parentFile)
        val state = dir.child(STATE)
        if (!state.isFile) return Status()
        val cfg = dir.child(THREADS)
        val loader = dir.child(LOADER)
        if (!loader.exists() || loader.sha() != SHA || !cfg.isFile || cfg.length() > 64) return Status(recovery = true)
        val text = cfg.readText()
        val count = text.substringBefore('\n').toIntOrNull() ?: return Status(recovery = true)
        val report = dir.child("unhobblex_working.txt")
        return Status(if (text.endsWith("# auto")) 0 else count,
            worked = report.length() > 0 && report.lastModified() > cfg.lastModified())
    }

    private fun verify(exe: File): File? {
        val game = Game.values().firstOrNull { it.exe.equals(exe.name, true) } ?: throw Failure(Problem.CORE)
        val dir = requireNotNull(exe.parentFile)
        val local = dir.child("PhysXCore.dll")
        if (game == Game.MAFIA && !local.exists()) {
            val pinned = dir.child(PIN).child("v2.8.3")
            if (game.matches(pinned.child("PhysXCore.dll")) && pinned.child("PhysXCooking.dll").isFile) return null
            if (dir.child(PIN).exists()) conflict()
            return listOf("3rd", "_3rd").firstNotNullOfOrNull { folder ->
                dir.parentFile?.child(folder)?.child(MSI)?.takeIf { it.isFile && it.length() == 26978304L }
            }
                ?: throw Failure(Problem.MSI_MISSING)
        }
        if (!game.matches(local) || (game == Game.METRO && !dir.child("cudart32_41_22.dll").isFile))
            throw Failure(Problem.CORE)
        return null
    }

    /** 7-Zip exposes MSI components as name.dll.GUID. Cooking must come from the same component. */
    fun runtimeFiles(extracted: File): Map<String, File> {
        val files = extracted.listFiles().orEmpty().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
        val core = files.firstOrNull { it.name.startsWith("PhysXCore.dll.", true) && Game.MAFIA.matches(it) }
            ?: throw Failure(Problem.CORE)
        val suffix = core.name.drop("PhysXCore.dll".length)
        val cooking = files.firstOrNull { it.name.equals("PhysXCooking.dll$suffix", true) ||
            it.name.equals("NxCooking.dll$suffix", true) } ?: throw Failure(Problem.CORE)
        val result = mutableMapOf("PhysXCore.dll" to core, "PhysXCooking.dll" to cooking)
        for (f in files) {
            val name = cuda.matchEntire(f.name)?.groupValues?.get(1) ?: continue
            if ("64" !in name) result[name] = f
        }
        return result
    }

    @Synchronized fun apply(exe: File, threads: Int?, loaderBytes: () -> ByteArray,
                            extract: (File) -> Map<String, File>) {
        val dir = requireNotNull(exe.parentFile)
        val state = dir.child(STATE)
        val cfg = dir.child(THREADS)
        if (threads == null) {
            if (state.exists()) restore(dir)
            return
        }
        require(threads in listOf(0, 2, 4, 6, 8))
        val count = if (threads == 0) Runtime.getRuntime().availableProcessors().coerceIn(2, 8) else threads
        val config = (if (threads == 0) "$count\n# auto" else "$count").toByteArray()
        val msi = verify(exe)
        if (state.exists()) {
            if (status(exe).recovery || msi != null || !managedConfig(cfg)) conflict()
            cfg.atomicWrite(config)
            return
        }
        val files = msi?.let(extract).orEmpty()
        install(dir, config, loaderBytes(), files)
    }

    /** Stage backups before publishing the loader. The journal allows recovery after a process exit. */
    internal fun install(dir: File, config: ByteArray, bytes: ByteArray, files: Map<String, File>) {
        val state = dir.child(STATE)
        val loader = dir.child(LOADER)
        val backup = dir.child("$LOADER.orig")
        val cfg = dir.child(THREADS)
        if (backup.exists() || cfg.exists() || (loader.exists() && loader.sha() == SHA)) conflict()
        val original = if (loader.exists()) loader.sha() else "system"
        val journal = listOf(original) + files.map { (name, f) -> "$name ${f.sha()}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (digest != SHA) throw Failure(Problem.IO)
        if (!state.createNewFile()) conflict()
        try {
            state.atomicWrite(journal.joinToString("\n").toByteArray())
            if (original != "system") {
                loader.copyTo(backup)
                if (backup.sha() != original) conflict()
            }
            if (files.isNotEmpty()) {
                val version = dir.child(PIN).child("v2.8.3")
                if (!version.mkdirs()) throw Failure(Problem.IO)
                files.forEach { (name, f) -> f.copyTo(version.child(name)) }
            }
            if (cfg.exists() || (if (loader.exists()) loader.sha() else "system") != original) conflict()
            cfg.atomicWrite(config)
            loader.atomicWrite(bytes)
            if (loader.sha() != SHA) conflict()
        } catch (e: Exception) {
            runCatching { restore(dir) }
            throw e
        }
    }

    private fun managedConfig(cfg: File) = cfg.isFile && cfg.length() <= 64 &&
        Regex("""[2-8](?:\n# auto)?""").matches(cfg.readText())

    private fun restore(dir: File) {
        val state = dir.child(STATE)
        if (!state.isFile || state.length() > 8192L) conflict()
        if (state.length() == 0L) {
            Files.delete(state.toPath())
            return
        }
        val record = state.readLines()
        val original = record.first()
        val loader = dir.child(LOADER)
        val backup = dir.child("$LOADER.orig")
        val current = if (loader.exists()) loader.sha() else "system"
        if (current != SHA && current != original) conflict()
        if (original != "system" && current != original && backup.sha() != original) conflict()
        if (current == SHA) {
            if (original == "system") Files.delete(loader.toPath())
            else loader.atomicWrite(backup.readBytes())
        }
        if (original != "system" && backup.exists() && backup.sha() == original) Files.delete(backup.toPath())
        val cfg = dir.child(THREADS)
        if (managedConfig(cfg)) Files.delete(cfg.toPath())
        if (record.size > 1) {
            val root = dir.child(PIN)
            val version = root.child("v2.8.3")
            for (line in record.drop(1)) {
                val name = line.substringBefore(' ')
                if (!Regex("""[a-zA-Z0-9_]+\.dll""").matches(name)) conflict()
                val f = version.child(name)
                if (f.exists() && f.sha() == line.substringAfter(' ')) Files.delete(f.toPath())
            }
            if (version.isDirectory) version.delete()
            if (root.isDirectory) root.delete()
        }
        Files.delete(state.toPath())
    }
}
