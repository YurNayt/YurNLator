package com.winlator.cmod.contents

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameScopeWrapperTest {
    @get:Rule val temp = TemporaryFolder()

    private fun elf(symbol: String) = ByteArray(64).apply {
        byteArrayOf(127, 69, 76, 70, 2, 1).copyInto(this)
        this[16] = 3
        this[18] = 183.toByte()
    } + symbol.toByteArray()

    @Test fun importsOnlyThePluginPairAndUsesPortablePaths() {
        val src = temp.newFolder()
        val dump = src.resolve("ghwrap").apply { mkdir() }
        val main = dump.resolve(GameScopeWrapper.LIBRARY)
        main.writeBytes(elf("vk_icdGetInstanceProcAddr"))
        dump.resolve(GameScopeWrapper.COMPAT).writeBytes(elf("gamescope_initialize_driver_compat"))
        dump.resolve("libvulkan_freedreno.so").writeText("unrelated")
        dump.resolve("usr_GameScopeV2.so").writeText("other version")
        dump.resolve("GameScopeVK_icd.json").writeText("/data/data/com.xiaoji.egggame.beta")
        val usr = temp.newFolder()
        val id = GameScopeWrapper.normalize(src, usr)
        assertTrue(id!!.startsWith(GameScopeWrapper.PREFIX))
        assertEquals(3, usr.walk().count { it.isFile })
        assertEquals(main.readBytes().toList(), usr.resolve("lib/" + main.name).readBytes().toList())
        val manifest = usr.resolve(GameScopeWrapper.ICD).readText()
        assertTrue(manifest.contains(main.name))
        assertFalse(manifest.contains("/data/"))
        assertEquals(id, GameScopeWrapper.normalize(usr, temp.newFolder()))
        main.appendText("v2")
        assertNotEquals(id, GameScopeWrapper.normalize(src, temp.newFolder()))
    }

    @Test fun ordinaryArchivesPassThroughButBrokenPairsFail() {
        val src = temp.newFolder()
        assertNull(GameScopeWrapper.normalize(src, temp.newFolder()))
        src.resolve(GameScopeWrapper.LIBRARY).writeBytes(elf("vk_icdGetInstanceProcAddr"))
        assertThrows(IllegalArgumentException::class.java) { GameScopeWrapper.normalize(src, temp.newFolder()) }
        src.resolve(GameScopeWrapper.COMPAT).writeBytes(elf("gamescope_initialize_driver_compat").apply { this[18] = 62 })
        assertThrows(IllegalArgumentException::class.java) { GameScopeWrapper.normalize(src, temp.newFolder()) }
    }
}
