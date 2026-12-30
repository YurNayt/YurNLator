package com.winlator.cmod.core

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileManagerOperationsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun preservesBomEncodingAndWindowsNewlines() {
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val file = folder.newFile()
            file.writeBytes("\uFEFFПривет\r\n".toByteArray(charset))
            val doc = TextDocument.read(file)
            assertEquals("Привет\n", doc.text)
            doc.save(file, doc.text + "test\n")
            assertArrayEquals("\uFEFFПривет\r\ntest\r\n".toByteArray(charset), file.readBytes())
        }
    }

    @Test fun savesPlainUtf8AndEmptyText() {
        val file = folder.newFile()
        TextDocument.read(file).save(file, "тест\n")
        assertEquals("тест\n", file.readText())
        TextDocument.read(file).save(file, "")
        assertEquals(0L, file.length())
    }

    @Test fun refusesConflictingEdit() {
        val file = folder.newFile()
        file.writeText("one")
        val doc = TextDocument.read(file)
        file.writeText("two")
        assertThrows(TextDocument.Changed::class.java) { doc.save(file, "three") }
        assertEquals("two", file.readText())
        assertEquals(1, folder.root.list()!!.size)
    }

    @Test fun rejectsOversizeOrInvalidTextWithoutOverwriting() {
        val file = folder.newFile()
        file.writeText("ok")
        val doc = TextDocument.read(file)
        assertThrows(TextDocument.TooLarge::class.java) { doc.save(file, "я".repeat(300000)) }
        assertEquals("ok", file.readText())
        file.writeBytes(byteArrayOf(-1))
        assertThrows(IOException::class.java) { TextDocument.read(file) }
        file.writeBytes(ByteArray(524289))
        assertThrows(TextDocument.TooLarge::class.java) { TextDocument.read(file) }
    }

    @Test fun renameStaysWithinDirectoryAndRejectsConflicts() {
        val file = folder.newFile("old")
        val existing = folder.newFile("taken")
        existing.writeText("unchanged")
        for (name in listOf("", " ", ".", "..", "../bad", "/bad", "a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { FileManagerOperations.rename(file, name) }
        }
        assertThrows(FileAlreadyExistsException::class.java) { FileManagerOperations.rename(file, "taken") }
        assertEquals("unchanged", existing.readText())
        FileManagerOperations.rename(file, "новое имя.txt")
        assertTrue(folder.root.resolve("новое имя.txt").isFile)
    }

    @Test fun deletingDirectoryDoesNotFollowWineDriveLinks() {
        val dir = folder.newFolder("dir")
        val outside = folder.newFolder("drive")
        outside.resolve("keep").writeText("data")
        Files.createSymbolicLink(dir.resolve("link").toPath(), outside.toPath())
        dir.resolve("file").writeText("inside")
        FileManagerOperations.delete(dir)
        assertFalse(dir.exists())
        assertEquals("data", outside.resolve("keep").readText())
    }
}
