package com.winlator.cmod.community

import com.winlator.cmod.inputcontrols.LayoutSet
import com.winlator.cmod.inputcontrols.LayoutSlot
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PortableLayoutsTest {
    private val group = LayoutSet(-2, "Race", listOf(LayoutSlot(10, "Car"), LayoutSlot(42, "Map")))
    private val data = """{"id":10,"name":"Car","layoutOpacity":0.7,"elements":[{"type":"LAYOUT","layoutMode":1,"layoutIds":[42,999,10],"customIconPath":"private"}]}"""

    @Test fun roundTripRebindsOnlyMembers() {
        val exported = PortableLayouts.export(group) { JSONObject(data) }!!
        assertFalse(exported.toString().contains("customIconPath"))
        assertFalse(exported.toString().contains("layoutIds"))
        val slots = PortableLayouts.clean(exported)!!.getJSONArray("slots")
        val local = PortableLayouts.materialize(slots.getJSONObject(0), listOf(70, 81))
        val button = local.getJSONArray("elements").getJSONObject(0)
        assertEquals("[81,70]", button.getJSONArray("layoutIds").toString())
        assertFalse(button.has("slotTargets"))
        assertEquals(0.7, local.getDouble("layoutOpacity"), 0.001)
        assertEquals("Map", slots.getJSONObject(1).getString("label"))
    }

    @Test fun rejectIncompleteAndDuplicateSets() {
        assertNull(PortableLayouts.clean(JSONObject("""{"slots":[]}""")))
        assertNull(PortableLayouts.export(group) { JSONObject() })
        val json = PortableLayouts.export(group) { JSONObject(data) }!!
        json.getJSONArray("slots").getJSONObject(1).put("label", "CAR")
        assertNull(PortableLayouts.clean(json))
    }

    @Test fun standaloneProfileDoesNotLinkToLocalIds() {
        val profile = PortableLayouts.cleanSingle(JSONObject(data))!!
        assertFalse(profile.has("id"))
        assertFalse(profile.toString().contains("layoutIds"))
    }
}
