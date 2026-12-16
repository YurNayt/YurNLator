package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.winlator.cmod.core.unpack.SevenZip
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.*
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/** Decode by signature, always into an empty staging directory. */
internal object LocalArchive {
    const val SMALL = 512L * 1024 * 1024

    fun name(context: Context, uri: Uri): String {
        val raw = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        return raw.replace(Regex("(?i)(\\.tar)?\\.(zip|7z|rar|tar|gz|tgz|xz|txz|zst|tzst|wcp|so)$"), "")
            .replace(Regex("[^\\p{L}\\p{N}._+()-]+"), "-").trim('-', '.').take(100).ifBlank { "local" }
    }

    fun extract(context: Context, uri: Uri, dir: File, limit: Long = SMALL, driver: Boolean = false) {
        context.contentResolver.openInputStream(uri)?.buffered()?.use { input ->
            unpack(input, dir, limit, driver) { write ->
                val tmp = File.createTempFile("package-", ".bin", context.cacheDir)
                try {
                    tmp.outputStream().use { copy(input, it, limit) }
                    unpackNative(context, tmp, write)
                } finally { tmp.delete() }
            }
        } ?: throw IOException("Cannot open archive")
    }

    private fun copy(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return total
            total += n
            require(total <= limit) { "Package too large" }
            output.write(buffer, 0, n)
        }
    }

    internal fun unpack(input: BufferedInputStream, dir: File, limit: Long, driver: Boolean,
                        native: ((String, InputStream) -> Unit) -> Unit) {
        require(dir.isDirectory && dir.list()?.isEmpty() == true)
        val root = dir.toPath().toAbsolutePath().normalize()
        var left = limit
        var entries = 0
        fun target(name: String): File {
            require(++entries <= 100000 && name.length <= 2048)
            val path = root.resolve(name.replace('\\', '/')).normalize()
            require(path.startsWith(root) && path.nameCount - root.nameCount <= 48)
            return path.toFile()
        }
        fun write(name: String, data: InputStream) {
            val file = target(name)
            file.parentFile?.mkdirs()
            require(file.createNewFile()) { "Duplicate file" }
            file.outputStream().use { left -= copy(data, it, left) }
            if (file.parentFile?.name == "bin" || file.name == "box64") file.setExecutable(true)
        }
        input.mark(6)
        val sig = DataInputStream(input).readInt()
        input.reset()
        when {
            sig ushr 16 == 0x504b -> ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) write(entry.name, zip)
                    else { target(entry.name).mkdirs(); require(zip.read() == -1) }
                }
            }
            sig == 0x52617221 || sig == 0x377abcaf -> native(::write)
            driver && sig == 0x7f454c46 -> write("libvulkan.so", input)
            else -> {
                val stream = when {
                    sig ushr 16 == 0x1f8b -> GZIPInputStream(input)
                    sig == 0xfd377a58.toInt() -> XZCompressorInputStream(input)
                    sig == 0x28b52ffd -> ZstdCompressorInputStream(input)
                    else -> input
                }
                val links = mutableListOf<Pair<File, String>>()
                TarArchiveInputStream(stream).use { tar ->
                    while (true) {
                        val item = tar.nextTarEntry ?: break
                        require(item.size in 0..left && tar.canReadEntryData(item))
                        when {
                            item.isDirectory -> target(item.name).mkdirs()
                            item.isSymbolicLink -> {
                                require(limit > SMALL)
                                val link = target(item.name)
                                val dest = link.toPath().parent.resolve(item.linkName).normalize()
                                require(dest.startsWith(root) && !File(item.linkName).isAbsolute)
                                links.add(link to item.linkName)
                            }
                            item.isLink -> throw IOException("Unsupported hard link")
                            item.isFile -> write(item.name, tar)
                            else -> throw IOException("Unsupported archive entry")
                        }
                    }
                }
                // Create links last so no archive writes through them.
                for ((file, link) in links) {
                    require(!file.toPath().startsWith(root.resolve("profile.json")))
                    require(file.parentFile!!.canonicalFile.toPath().startsWith(root))
                    file.parentFile?.mkdirs()
                    Files.createSymbolicLink(file.toPath(), File(link).toPath())
                }
                for ((file, _) in links) {
                    require(file.toPath().toRealPath().startsWith(root))
                }
            }
        }
        require(entries > 0)
    }

    // 7zz handles RAR and 7z. Stream members to our own bounded writer, never let
    // the external process choose paths or create links in the destination.
    private fun unpackNative(context: Context, tmp: File, write: (String, InputStream) -> Unit) {
        fun run(vararg args: String, read: (InputStream) -> Unit) {
            val p = SevenZip.newProcess(context, *args, "-bse0", "-p-", "-y").start()
            try {
                p.outputStream.close()
                p.inputStream.use(read)
                require(p.waitFor() == 0) { "Cannot read archive" }
            } finally { p.destroy() }
        }
        val names = mutableListOf<String>()
        run("l", "-slt", "-ba", tmp.path) { input ->
            var name: String? = null
            input.bufferedReader().forEachLine { line ->
                when {
                    line.startsWith("Path = ") -> name = line.substring(7)
                    line == "Folder = +" || line.startsWith("Attributes = D") -> name = null
                    line.isBlank() -> {
                        name?.let { names.add(it) }
                        name = null
                        require(names.size <= 10000)
                    }
                }
            }
            name?.let { names.add(it) }
        }
        for (name in names) run("x", "-so", "-spd", tmp.path, "--", name) { write(name, it) }
    }
}
