package com.winlator.cmod.contents

import org.junit.Assert.*
import org.junit.Test

class ComponentSelectionTest {
    @Test fun maliTargets() {
        val gpu = "Immortalis-G720 MC12"
        assertEquals(12, PanVkTargets.models[PanVkTargets.model(gpu)])
        assertNull(PanVkTargets.warningTarget(gpu, "panvk-kbase-v26.3.1"))
        assertNull(PanVkTargets.warningTarget(gpu, "PanVK-v12-CSF"))
        assertNull(PanVkTargets.warningTarget(gpu, "PanVK-v6-v14"))
        assertEquals("G615", PanVkTargets.warningTarget(gpu, "PanVK-G615-v11-CSF"))
        assertEquals("v9", PanVkTargets.warningTarget(gpu, "PanVK-v9-JM"))
        assertNull(PanVkTargets.warningTarget("Mali-G57 MC2", "PanVK-v9-JM"))
        assertNull(PanVkTargets.warningTarget("Mali-G57", "PanVK-v11.0.1"))
        assertNull(PanVkTargets.warningTarget("Mali-G615", "panvk_faux123_universal_v2.0.0"))
        assertNotNull(PanVkTargets.warningTarget(gpu, "panvk_faux123_universal_v2.0.0"))
        assertNull(PanVkTargets.warningTarget(gpu, "System"))
    }

    private val releases = """[{"assets":[
        {"browser_download_url":"https://example.org/DXVK-2.5.wcp.xz"},
        {"browser_download_url":"https://example.org/WOWBox64-1.wcp"},
        {"browser_download_url":"https://example.org/GE-Proton-11.wcp.zst"},
        {"browser_download_url":"https://example.org/wrapper.tzst"},
        {"browser_download_url":"https://example.org/file.zip"}
    ]}]"""

    @Test fun githubCategories() {
        assertEquals("DXVK-2.5", ComponentFeed.parse(releases, "DXVK").single().name)
        assertEquals("Proton", ComponentFeed.parse(releases, "wine").single().type)
        assertTrue(ComponentFeed.parse(releases, "Box64").isEmpty())
        assertEquals("WOWBox64", ComponentFeed.parse(releases, "WOWBox64").single().type)
        assertEquals("wrapper", ComponentFeed.parse(releases, "Wrapper").single().name)
    }

    @Test fun catalogs() {
        val json = """[{"type":"FEXCore","verName":"a","verCode":3,"remoteUrl":"https://example.org/a.wcp"},
            {"type":"DXVK","verName":"b","remoteUrl":"file:///b.wcp"}]"""
        assertEquals(3, ComponentFeed.parse(json, "FEXCore").single().code)
        assertTrue(ComponentFeed.parse(json, "DXVK").isEmpty())
        assertTrue(ComponentFeed.parse("bad json", "DXVK").isEmpty())
        val wrappers = """{"wrappers":[{"name":"a","url":"https://example.org/a.tzst","gpuTargets":["mali"]}]}"""
        assertEquals(listOf("mali"), ComponentFeed.parse(wrappers, "Wrapper").single().targets)
    }
}
