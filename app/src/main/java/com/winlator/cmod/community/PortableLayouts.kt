package com.winlator.cmod.community

import com.winlator.cmod.inputcontrols.LayoutSet
import org.json.JSONArray
import org.json.JSONObject

/** Only slot positions travel between devices. Never resolve a sender's profile ID locally. */
internal object PortableLayouts {
    private val ELEMENT_KEYS = setOf(
        "type", "shape", "bindings", "scale", "x", "y", "toggleSwitch", "text", "iconId", "opacity",
        "customColor", "mouseMoveMode", "turbo", "range", "orientation",
    )

    internal fun cleanSingle(src: JSONObject, allowEmpty: Boolean = false): JSONObject? {
        val elements = src.optJSONArray("elements") ?: JSONArray()
        val controllers = src.optJSONArray("controllers")
        if (!allowEmpty && elements.length() == 0 && (controllers == null || controllers.length() == 0)) return null
        if (elements.length() > 400 || (controllers?.length() ?: 0) > 16) return null
        val out = JSONObject()
        out.put("name", src.optString("name").replace(Regex("[\\u0000-\\u001f/\\\\]"), " ").trim().take(60).ifBlank { "Controls" })
        out.put("cursorSpeed", src.optDouble("cursorSpeed", 1.0).takeIf { it.isFinite() } ?: 1.0)
        if (src.optInt("themeColor", 0) != 0) out.put("themeColor", src.optInt("themeColor"))
        if (src.has("layoutOpacity")) out.put("layoutOpacity", src.optDouble("layoutOpacity", 1.0)
            .takeIf { it.isFinite() }?.coerceIn(0.1, 1.0) ?: 1.0)
        val cleanElements = JSONArray()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val c = JSONObject()
            e.keys().forEach { k -> if (k in ELEMENT_KEYS) c.put(k, e.get(k)) }
            if (allowEmpty && c.optString("type") == "LAYOUT") {
                c.put("layoutMode", e.optInt("layoutMode").coerceIn(0, 3))
                c.put("slotTargets", e.optJSONArray("slotTargets") ?: JSONArray())
            }
            if (c.has("type")) cleanElements.put(c)
        }
        out.put("elements", cleanElements)
        if (controllers != null && controllers.length() > 0) out.put("controllers", controllers)
        return out
    }

    private fun buttons(profile: JSONObject, edit: (JSONObject) -> Unit) {
        val elements = profile.optJSONArray("elements") ?: return
        for (i in 0 until elements.length()) {
            val element = elements.optJSONObject(i) ?: continue
            if (element.optString("type") == "LAYOUT") edit(element)
        }
    }

    fun export(set: LayoutSet, read: (Int) -> JSONObject): JSONObject? {
        if (!set.valid()) return null
        val slots = JSONArray()
        for (slot in set.slots) {
            val profile = read(slot.id).put("label", slot.label)
            buttons(profile) { button ->
                val targets = JSONArray()
                val ids = button.optJSONArray("layoutIds") ?: JSONArray()
                for (i in 0 until ids.length()) {
                    val index = set.slots.indexOfFirst { it.id == ids.optInt(i) }
                    if (index >= 0) targets.put(index)
                }
                button.put("slotTargets", targets)
            }
            slots.put(profile)
        }
        return clean(JSONObject().put("name", set.name).put("slots", slots))
    }

    fun clean(src: JSONObject): JSONObject? {
        val slots = src.optJSONArray("slots") ?: return null
        if (slots.length() !in 2..LayoutSet.LIMIT) return null
        val name = cleanSingle(src, true)?.getString("name") ?: return null
        val labels = mutableSetOf<String>()
        val out = JSONArray()
        var populated = false
        for (i in 0 until slots.length()) {
            val raw = slots.optJSONObject(i) ?: return null
            val label = raw.optString("label").filterNot { it.isISOControl() }.trim().take(60)
            if (label.isBlank() || !labels.add(label.lowercase()) || raw.has("slots")) return null
            val profile = cleanSingle(raw, true) ?: return null
            if (profile.getJSONArray("elements").length() > 0 || profile.has("controllers")) populated = true
            buttons(profile) { button ->
                val indices = button.getJSONArray("slotTargets")
                val clean = JSONArray()
                for (j in 0 until minOf(indices.length(), LayoutSet.LIMIT)) {
                    val index = indices.optInt(j, -1)
                    if (index in 0 until slots.length()) clean.put(index)
                }
                button.put("slotTargets", clean)
            }
            out.put(profile.put("label", label))
        }
        return if (populated) JSONObject().put("name", name).put("slots", out) else null
    }

    fun materialize(slot: JSONObject, ids: List<Int>): JSONObject {
        val profile = JSONObject(slot.toString())
        profile.remove("label")
        buttons(profile) { button ->
            val indices = button.remove("slotTargets") as JSONArray
            val local = JSONArray()
            for (i in 0 until indices.length()) local.put(ids[indices.getInt(i)])
            button.put("layoutIds", local)
        }
        return profile
    }
}
