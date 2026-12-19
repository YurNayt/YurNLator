package com.winlator.cmod.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnhobbleXTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir by lazy { folder.newFolder("pc") }
    private val exe by lazy { File(dir, "Mafia2.exe").apply { createNewFile() } }
    private val loader by lazy { File(dir, "PhysXLoader.dll") }
    private val bytes by lazy {
        listOf("src/main", "app/src/main").map { File(it, "assets/unhobblex/PhysXLoader.dll") }
            .first { it.isFile }.readBytes()
    }
    private fun disable() = UnhobbleX.apply(exe, null, { error("no loader required") }, { error("no extract") })
    private fun install(files: Map<String, File> = emptyMap()) =
        UnhobbleX.install(dir, "4".toByteArray(), bytes, files)

    @Test fun resolvesClassicAndLauncherOnly() {
        assertEquals(exe, UnhobbleX.target(exe))
        assertEquals(exe, UnhobbleX.target(folder.newFile("Launcher.exe")))
        assertNull(UnhobbleX.target(folder.newFile("Mafia2DefinitiveEdition.exe")))
    }

    @Test fun missingOrWrongRuntimeLeavesGameAlone() {
        loader.writeText("stock")
        fun attempt() = runCatching { UnhobbleX.apply(exe, 4, { bytes }, { error("no MSI") }) }
            .exceptionOrNull() as UnhobbleX.Failure
        assertEquals(UnhobbleX.Problem.MSI_MISSING, attempt().problem)
        File(dir, "physxcore.DLL").writeText("unknown")
        assertEquals(UnhobbleX.Problem.CORE, attempt().problem)
        assertEquals("stock", loader.readText())
        assertFalse(File(dir, "PhysXLoader.dll.orig").exists())
    }

    @Test fun malformedMsiCannotInstall() {
        val msi = File(folder.newFolder("3RD"), UnhobbleX.MSI)
        java.io.RandomAccessFile(msi, "rw").use { it.setLength(26978304) }
        val error = runCatching { UnhobbleX.apply(exe, 0, { bytes }) {
            assertEquals(msi, it)
            UnhobbleX.runtimeFiles(dir)
        } }.exceptionOrNull() as UnhobbleX.Failure
        assertEquals(UnhobbleX.Problem.CORE, error.problem)
        assertFalse(loader.exists())
    }

    @Test fun restoresOriginalAndRemovesOnlyOwnRuntime() {
        loader.writeText("stock")
        val core = folder.newFile("core").apply { writeText("runtime") }
        install(mapOf("PhysXCore.dll" to core))
        assertArrayEquals(bytes, loader.readBytes())
        assertEquals(4, UnhobbleX.status(exe).threads)
        assertFalse(UnhobbleX.status(exe).worked)
        val unrelated = File(dir, "UnhobbleX_PhysX/v2.8.3/other").apply { writeText("keep") }
        disable()
        assertEquals("stock", loader.readText())
        assertFalse(File(dir, "physx_par.txt").exists())
        assertFalse(File(unrelated.parentFile, "PhysXCore.dll").exists())
        assertEquals("keep", unrelated.readText())
        disable()
    }

    @Test fun restoresSystemLoaderAfterInterruptedSetup() {
        install()
        File(dir, "physx_par.txt").delete()
        assertTrue(UnhobbleX.status(exe).recovery)
        disable()
        assertFalse(loader.exists())
        assertEquals(listOf(exe.name), dir.list()!!.toList())
    }

    @Test fun protectsForeignChangesAndBackups() {
        val backup = File(dir, "PhysXLoader.dll.orig").apply { writeText("other") }
        assertTrue(runCatching { install() }.isFailure)
        assertEquals("other", backup.readText())
        backup.delete()
        loader.writeText("stock")
        install()
        loader.writeText("updated")
        assertTrue(runCatching { disable() }.isFailure)
        assertEquals("updated", loader.readText())
        assertEquals("stock", backup.readText())
    }

    @Test fun rejectsSymlinkedLoader() {
        val outside = folder.newFile("external").apply { writeText("safe") }
        Files.createSymbolicLink(loader.toPath(), outside.toPath())
        assertTrue(runCatching { install() }.isFailure)
        assertEquals("safe", outside.readText())
    }
}
