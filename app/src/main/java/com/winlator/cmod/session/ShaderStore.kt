package com.winlator.cmod.session

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest

/** Only regular files in the private shader tree belong to this manager. */
internal object ShaderStore {
    // Empty holds from older builds could mean either a timeout or device loss.
    fun pause(profile: File): String? {
        val hold = File(profile, "hold")
        return when {
            File(profile, "lost").exists() -> "gpu_pause"
            !hold.exists() -> null
            hold.length() == 0L -> "legacy_pause"
            else -> "replay_pause"
        }
    }

    fun key(vararg parts: String): String = MessageDigest.getInstance("SHA-256")
        .digest(parts.joinToString("\u0000").toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    fun files(dir: File) = dir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }
        .filter { !Files.isSymbolicLink(it.toPath()) && it.isFile }

    fun size(dir: File) = files(dir).sumOf { it.length() }
    fun clear(dir: File) {
        if (Files.isSymbolicLink(dir.toPath())) return
        dir.listFiles()?.forEach {
            if (Files.isSymbolicLink(it.toPath())) it.delete()
            else if (it.isDirectory) clear(it) else it.delete()
        }
        dir.delete()
    }
    fun archives(dir: File) = files(dir).filter { it.extension == "foz" && it.length() > 16 }
        .sortedBy { it.path }.toList()

    // A Fossilize v5/v6 record has a 40-byte hexadecimal key and a 16-byte size header.
    // Skip compressed payloads. A cut-off record invalidates its session, not the old cache.
    fun index(files: List<File>): Set<Long> {
        val hashes = HashSet<Long>()
        val name = ByteArray(40)
        for (file in files) RandomAccessFile(file, "r").use { db ->
            val length = db.length()
            val magic = ByteArray(16)
            db.readFully(magic)
            require(magic[0] == 0x81.toByte() && String(magic, 1, 11, Charsets.US_ASCII) == "FOSSILIZEDB" &&
                magic[15].toInt() in 5..6)
            while (db.filePointer < length) {
                db.readFully(name)
                val size = Integer.reverseBytes(db.readInt()).toLong() and 0xffffffffL
                val next = db.filePointer + 12 + size
                require(next <= length)
                if (name[23].toInt() in 54..55 || name[23].toInt() == 57) {
                    hashes += java.lang.Long.parseUnsignedLong(String(name, 24, 16, Charsets.US_ASCII), 16)
                    require(hashes.size <= 1000000)
                }
                db.seek(next)
            }
        }
        return hashes
    }

    fun stamp(inputs: List<File>) = key(*inputs.map { "${it.name}:${it.length()}:${it.lastModified()}" }.toTypedArray())

    fun store(file: File, value: String) {
        val temp = File.createTempFile("update", ".part", file.parentFile)
        try {
            temp.writeText(value)
            check(temp.renameTo(file))
        } finally { temp.delete() }
    }

    // Remove whole recordings, never individual dependent Fossilize files.
    fun prune(profile: File, limit: Long) {
        var total = size(profile)
        val sessions = File(profile, "runs").listFiles().orEmpty().sortedBy { it.name }
        for (dir in sessions) {
            if (total <= limit) return
            val bytes = size(dir)
            clear(dir)
            total -= bytes
        }
        if (total > limit) {
            clear(File(profile, "mesa"))
            if (size(profile) > limit) File(profile, "ready.vkpc").delete()
            File(profile, "stamp").delete()
        }
    }
}
