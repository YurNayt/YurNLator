package com.winlator.cmod.container

import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContainerShortcutCopyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun overlappingFoldersAreCountedOnce() {
        assertEquals(listOf("Games/A", "Games/AA"),
            ContainerShortcutCopy.topFolders(listOf("Games/A/Data", "Games/AA", "Games/A", "Games/A")))
    }

    @Test fun installationCopiesOnlyIntoTheNewTree() {
        val source = folder.newFolder("game").toPath()
        val stage = folder.newFolder("stage").toPath()
        Files.write(source.resolve("game.exe"), byteArrayOf(1, 2, 3))
        Files.createDirectory(source.resolve("empty"))
        val target = stage.resolve("Game")

        ContainerShortcutCopy.copyInstallation(source, target, 3) {}

        assertArrayEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(target.resolve("game.exe")))
        assertTrue(Files.isDirectory(target.resolve("empty")))
        Files.write(target.resolve("game.exe"), byteArrayOf(4))
        assertArrayEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(source.resolve("game.exe")))
    }

    @Test fun installationCannotExceedTheApprovedSize() {
        val source = folder.newFolder("game").toPath()
        val target = folder.newFolder("stage").toPath().resolve("Game")
        Files.write(source.resolve("game.exe"), byteArrayOf(1, 2, 3))
        assertThrows(ContainerShortcutCopy.PlanChanged::class.java) {
            ContainerShortcutCopy.copyInstallation(source, target, 2) {}
        }
        assertFalse(Files.exists(target.resolve("game.exe")))
    }

    @Test fun symlinksAndRegistryFilesAreRejected() {
        val source = folder.newFolder("game").toPath()
        val target = folder.newFolder("stage").toPath().resolve("Game")
        val external = folder.newFile("external").toPath()
        val link = Files.createSymbolicLink(source.resolve("game.exe"), external)
        assertThrows(IOException::class.java) { ContainerShortcutCopy.copyInstallation(source, target, 0) {} }
        assertFalse(Files.exists(target.resolve("game.exe")))
        Files.delete(link)
        Files.createFile(source.resolve("system.reg"))
        assertThrows(IOException::class.java) { ContainerShortcutCopy.copyInstallation(source, target, 0) {} }
        assertFalse(Files.exists(target.resolve("system.reg")))
    }

    @Test fun cancellationLeavesTheSourceIntactAndDoesNotStartWriting() {
        val source = folder.newFolder("game").toPath()
        val target = folder.newFolder("stage").toPath().resolve("Game")
        Files.write(source.resolve("game.exe"), byteArrayOf(1))
        assertThrows(InterruptedException::class.java) {
            ContainerShortcutCopy.copyInstallation(source, target, 1) { throw InterruptedException() }
        }
        assertFalse(Files.exists(target))
        assertArrayEquals(byteArrayOf(1), Files.readAllBytes(source.resolve("game.exe")))
    }
}
