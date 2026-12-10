package com.winlator.cmod.container

import com.winlator.cmod.core.ExternalDrives
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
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

    @Test fun selectingOnlyTheNestedGameUsesOnlyItsFolderAndSize() {
        val parent = ContainerShortcutCopy.Entry("Parent.desktop", "one", "", "", "Games/Parent", null)
        val child = ContainerShortcutCopy.Entry("Child.desktop", "two", "", "", "Games/Parent/Child", null)
        val parentFolder = ContainerShortcutCopy.Folder("Games/Parent", 500L)
        val childFolder = ContainerShortcutCopy.Folder("Games/Parent/Child", 120L)
        val preview = ContainerShortcutCopy.Plan(1, listOf(parent, child), listOf(parentFolder, childFolder), emptyList())
        assertEquals(listOf(parentFolder), preview.foldersToCopy())
        val selected = preview.without(setOf(parent.selectionKey))
        assertEquals(listOf(child), selected.entries)
        assertEquals(listOf(childFolder), selected.foldersToCopy())
    }

    @Test fun usbDriveWorksWithEitherAndroidMountAndPreservesItsLetter() {
        val mount = "/storage/A1B2-C3D4"
        val alternate = "/mnt/media_rw/A1B2-C3D4"
        val storage = ExternalDrives.identity(File(mount, "Games"))
        val executable = ExternalDrives.identity(File(alternate, "Games/Title/game.exe"))
        assertEquals(ExternalDrives.identity(File(mount, "Games/Title/game.exe")), executable)
        assertEquals('E', ContainerShortcutCopy.sharedDrive('E', executable, mapOf('E' to storage)))
        assertEquals('E', ContainerShortcutCopy.sharedDrive(null, executable, mapOf('E' to storage)))
        assertNull(ContainerShortcutCopy.sharedDrive('F', executable, mapOf('E' to storage)))
        assertNull(ContainerShortcutCopy.sharedDrive(null, executable, mapOf('E' to Paths.get("$mount/Other"))))
        assertNull(ContainerShortcutCopy.sharedDrive(null, executable, mapOf('C' to storage, 'Z' to storage)))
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
