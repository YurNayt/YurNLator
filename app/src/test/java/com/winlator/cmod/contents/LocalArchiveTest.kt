package com.winlator.cmod.contents

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    private fun unpack(path: String, data: ByteArray, limit: Long = 4096) = temp.newFolder().also { dir ->
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry(path))
            it.write(data)
        }
        LocalArchive.unpack(bytes.toByteArray().inputStream().buffered(), dir, limit, false) {
            error("Expected ZIP")
        }
    }

    @Test fun rejectsTraversalAndExcessOutput() {
        for (path in listOf("../outside", "..\\outside", "/outside")) {
            assertThrows(IllegalArgumentException::class.java) { unpack(path, byteArrayOf(1)) }
        }
        assertFalse(temp.root.resolve("outside").exists())
        assertThrows(IllegalArgumentException::class.java) { unpack("big", ByteArray(5000)) }
    }

    @Test fun infersTargetByMachineEvenWithoutFolderHints() {
        val pe = ByteArray(128)
        "MZ".toByteArray().copyInto(pe)
        pe[60] = 64
        "PE".toByteArray().copyInto(pe, 64)
        pe[68] = 0x4c
        pe[69] = 1
        val dir = unpack("release/d3d11.dll", pe)
        val profile = LocalPackages.infer(dir, "test")
        assertEquals("DXVK", profile.getString("type"))
        assertEquals("${'$'}{syswow64}/d3d11.dll", profile.getJSONArray("files").getJSONObject(0).getString("target"))
        dir.resolve("d3d12.dll").writeBytes(pe)
        assertThrows(IllegalArgumentException::class.java) { LocalPackages.infer(dir, "test") }
    }

    @Test fun rejectsUnknownAndInvalidPayloads() {
        for (leaf in listOf("readme", "box64", "d3d12.dll")) {
            val dir = unpack(leaf, ByteArray(100))
            assertTrue(runCatching { LocalPackages.infer(dir, "test") }.isFailure)
        }
    }
}
