package com.winlator.cmod.session

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ShaderStoreTest {
    @Test fun pauseReasons() {
        val root = Files.createTempDirectory("pauses").toFile()
        try {
            assertNull(ShaderStore.pause(root))
            val marker = File(root, "hold")
            marker.createNewFile()
            assertEquals("legacy_pause", ShaderStore.pause(root))
            ShaderStore.store(marker, "archive")
            assertEquals("replay_pause", ShaderStore.pause(root))
            File(root, "lost").createNewFile()
            assertEquals("gpu_pause", ShaderStore.pause(root))
        } finally { ShaderStore.clear(root) }
    }

    @Test fun options() {
        val profile = ShaderOptions("auto", 4, 1024, true, diagnostics = true)
        assertEquals(profile, ShaderOptions.parse(profile.encode()))
        assertEquals("off", ShaderOptions.parse("").mode)
        assertEquals(512, ShaderOptions.parse("manual,42,-5,true,true,true,true,true").limit)
        assertNotEquals(ShaderStore.key("ab", "c"), ShaderStore.key("a", "bc"))
    }

    @Test fun archive() {
        val root = Files.createTempDirectory("foz").toFile()
        try {
            val file = File(root, "one.foz")
            file.outputStream().use { out ->
                out.write(129)
                out.write("FOSSILIZEDB".toByteArray())
                out.write(byteArrayOf(0, 0, 0, 6))
                for (tag in listOf(4, 6, 6, 7)) {
                    out.write(("%024x%016x".format(tag, tag)).toByteArray())
                    out.write(ByteArray(16))
                }
            }
            assertEquals(setOf(6L, 7L), ShaderStore.index(listOf(file)))
            file.appendText("truncated")
            assertTrue(runCatching { ShaderStore.index(listOf(file)) }.isFailure)
        } finally { ShaderStore.clear(root) }
    }

    @Test fun trimOldestOnly() {
        val root = Files.createTempDirectory("profile").toFile()
        try {
            for (id in 1..2) File(root, "runs/$id").apply { mkdirs(); File(this,"a.foz").writeBytes(ByteArray(32)) }
            ShaderStore.prune(root, 40)
            assertFalse(File(root, "runs/1").exists())
            assertEquals(32L, ShaderStore.size(root))
        } finally { ShaderStore.clear(root) }
    }
}
