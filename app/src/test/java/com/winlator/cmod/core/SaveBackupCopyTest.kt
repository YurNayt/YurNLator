package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SaveBackupCopyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun copiesSavesAndLeavesTheSourceAndOtherPrefixFilesAlone() {
        val source = prefix(1)
        val target = prefix(2)
        val original = save(source, "xuser/Saved Games/game/save.dat", "source save")
        val existing = save(target, "xuser/Documents/template.dat", "template")
        save(source, "xuser/AppData/Local/game/Cache/data.bin", "cache")
        save(source, "xuser/Documents/user.reg", "registry")
        File(source.rootDir, ".wine/system.reg").writeText("original registry")
        File(target.rootDir, ".wine/system.reg").writeText("fresh registry")

        assertEquals(SaveBackup.CopyStatus.COPIED, SaveBackup.copyToFreshPrefix(source, target))

        val copied = File(users(target), "xuser/Saved Games/game/save.dat")
        assertEquals("source save", copied.readText())
        copied.writeText("modified copy")
        assertEquals("source save", original.readText())
        assertEquals("template", existing.readText())
        assertEquals("fresh registry", File(target.rootDir, ".wine/system.reg").readText())
        assertFalse(File(users(target), "xuser/Documents/user.reg").exists())
        assertFalse(File(users(target), "xuser/AppData/Local/game/Cache/data.bin").exists())
        assertNoArchive(target)
    }

    @Test fun noSavesDoesNotCreateAnArchive() {
        val target = prefix(2)
        assertEquals(SaveBackup.CopyStatus.NO_FILES, SaveBackup.copyToFreshPrefix(prefix(1), target))
        assertNoArchive(target)
    }

    @Test fun doesNotFollowLinkedSaveDirectoriesInEitherPrefix() {
        val source = prefix(1)
        val target = prefix(2)
        val outside = folder.newFolder("outside")
        val outsideSave = File(outside, "save.dat").apply { writeText("outside") }
        val sourceUser = File(users(source), "xuser").apply { mkdir() }
        Files.createSymbolicLink(File(sourceUser, "Documents").toPath(), outside.toPath())
        assertEquals(SaveBackup.CopyStatus.NO_FILES, SaveBackup.copyToFreshPrefix(source, target))

        save(source, "xuser/Saved Games/save.dat", "new save")
        val targetUser = File(users(target), "xuser").apply { mkdir() }
        Files.createSymbolicLink(File(targetUser, "Saved Games").toPath(), outside.toPath())
        assertThrows(IOException::class.java) { SaveBackup.copyToFreshPrefix(source, target) }
        assertEquals("outside", outsideSave.readText())
        assertNoArchive(target)
    }

    @Test fun insufficientSpaceDoesNotCreateAnArchive() {
        val source = prefix(1)
        val target = prefix(2)
        val file = save(source, "xuser/Documents/large.dat", "")
        RandomAccessFile(file, "rw").use { it.setLength(target.rootDir.usableSpace / 2 + 4096) }
        assertEquals(SaveBackup.CopyStatus.NO_SPACE, SaveBackup.copyToFreshPrefix(source, target))
        assertNoArchive(target)
    }

    @Test fun cancelledTransferDoesNotCreateAnArchive() {
        val source = prefix(1)
        val target = prefix(2)
        save(source, "xuser/Documents/save.dat", "save")
        try {
            Thread.currentThread().interrupt()
            assertThrows(InterruptedException::class.java) { SaveBackup.copyToFreshPrefix(source, target) }
        } finally {
            Thread.interrupted()
        }
        assertFalse(File(users(target), "xuser/Documents/save.dat").exists())
        assertNoArchive(target)
    }

    private fun prefix(id: Int) = Container(id).apply {
        rootDir = folder.newFolder("prefix-$id")
        check(users(this).mkdirs())
    }

    private fun users(container: Container) = File(container.rootDir, ".wine/drive_c/users")

    private fun save(container: Container, path: String, contents: String) = File(users(container), path).apply {
        parentFile?.mkdirs()
        writeText(contents)
    }

    private fun assertNoArchive(container: Container) {
        assertFalse(container.rootDir.listFiles().orEmpty().any { it.name.startsWith(".saves-") })
    }
}
