package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Keep the source bytes for conflict detection and preserve Windows encodings and line breaks. */
internal class TextDocument private constructor(private val original: ByteArray) {
    class TooLarge : IOException()
    class Changed : IOException()

    private val charset = when {
        original.startsWithBytes(0xff, 0xfe) -> Charsets.UTF_16LE
        original.startsWithBytes(0xfe, 0xff) -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    private val prefix = when {
        charset != Charsets.UTF_8 -> 2
        original.startsWithBytes(0xef, 0xbb, 0xbf) -> 3
        else -> 0
    }
    private val decoded = charset.newDecoder().decode(ByteBuffer.wrap(original, prefix, original.size - prefix)).toString()
    private val crlf = "\r\n" in decoded && '\n' !in decoded.replace("\r\n", "")
    val text = if (crlf) decoded.replace("\r\n", "\n") else decoded

    init {
        if ('\u0000' in text) throw IOException("Binary data")
    }

    fun save(file: File, value: String) {
        if (value.length > LIMIT) throw TooLarge()
        val contents = if (crlf) value.replace("\r\n", "\n").replace("\n", "\r\n") else value
        val encoded = charset.newEncoder().encode(CharBuffer.wrap(contents))
        if (encoded.remaining() + prefix > LIMIT) throw TooLarge()
        val target = file.canonicalFile
        val temp = File.createTempFile(".yurn-", ".tmp", target.parentFile)
        try {
            temp.outputStream().use {
                it.write(original, 0, prefix)
                it.channel.writeFully(encoded)
                it.fd.sync()
            }
            if (!readBytes(target).contentEquals(original)) throw Changed()
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun java.nio.channels.FileChannel.writeFully(bytes: ByteBuffer) {
        while (bytes.hasRemaining()) write(bytes)
    }

    companion object {
        private const val LIMIT = 512 * 1024
        private fun ByteArray.startsWithBytes(vararg bytes: Int) =
            size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

        private fun readBytes(file: File): ByteArray {
            if (!file.isFile) throw IOException("Not a regular file")
            if (file.length() > LIMIT) throw TooLarge()
            return file.inputStream().use { input ->
                val data = java.io.ByteArrayOutputStream()
                val block = ByteArray(8192)
                while (true) {
                    val count = input.read(block)
                    if (count < 0) break
                    if (data.size() + count > LIMIT) throw TooLarge()
                    data.write(block, 0, count)
                }
                data.toByteArray()
            }
        }

        fun read(file: File) = TextDocument(readBytes(file))
    }
}
