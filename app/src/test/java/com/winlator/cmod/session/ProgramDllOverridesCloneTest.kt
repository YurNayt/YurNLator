package com.winlator.cmod.session

import com.winlator.cmod.components.offline.WineRegistryFile
import com.winlator.cmod.session.ProgramDllOverrides.Entry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProgramDllOverridesCloneTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun rdr2UsesBuiltinVulkanInANewPrefix() {
        val rules = ProgramDllOverrides.mergeForClone(emptyList(), listOf("RDR2.exe"), rdr2 = true) {
            mapOf("vulkan-1" to "native")
        }
        assertEquals(listOf(Entry("RDR2.exe", "vulkan-1", "builtin")), rules)
    }

    @Test fun explicitRulesSurviveAndTakePrecedence() {
        val explicit = listOf(Entry("rdr2.EXE", "*vulkan-1", "native,builtin"), Entry("Launcher.exe", "dcomp", "builtin"))
        val rules = ProgramDllOverrides.mergeForClone(explicit, listOf("RDR2.exe"), rdr2 = true) {
            mapOf("vulkan-1.dll" to "b", "dsound" to "n,b")
        }
        assertEquals(explicit + Entry("RDR2.exe", "dsound", "native,builtin"), rules)
    }

    @Test fun importsOnlyScopedNamedDllRulesAndLeavesSourceUnchanged() {
        val file = folder.newFile("user.reg")
        val original = """
            WINE REGISTRY Version 2

            [Software\\Wine\\DllOverrides]
            "dxgi"="n"

            [Software\\Wine\\AppDefaults\\Game.exe\\DllOverrides]
            "dsound"="b"
            "msctf"=""
            "C:\\Games\\game\\private"="n"
            "other"=dword:00000000

            [Software\\Wine\\AppDefaults\\Other.exe\\DllOverrides]
            "winhttp"="n"
        """.trimIndent()
        file.writeText(original)
        val registry = WineRegistryFile(file)
        val rules = ProgramDllOverrides.mergeForClone(emptyList(), listOf("game.exe"), rdr2 = false) { exe ->
            registry.stringValues("Software\\Wine\\AppDefaults\\$exe\\DllOverrides")
        }
        assertEquals(listOf(Entry("game.exe", "dsound", "builtin"), Entry("game.exe", "msctf", "")), rules)
        assertEquals(original, file.readText())
    }
}
