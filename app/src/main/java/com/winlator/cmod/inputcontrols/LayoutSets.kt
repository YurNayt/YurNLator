package com.winlator.cmod.inputcontrols

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object LayoutSets {
    private fun prefs(context: Context) = context.getSharedPreferences("controls_layout_sets", Context.MODE_PRIVATE)

    private fun decode(id: Int, raw: String): LayoutSet? = runCatching {
        val json = JSONObject(raw)
        val items = json.getJSONArray("slots")
        val slots = (0 until minOf(LayoutSet.LIMIT, items.length())).map {
            val item = items.getJSONObject(it)
            LayoutSlot(item.getInt("id"), item.getString("label"))
        }
        LayoutSet(id, json.getString("name"), slots)
    }.getOrNull()

    @JvmStatic fun all(context: Context) = prefs(context).all.mapNotNull { (key, value) ->
        key.toIntOrNull()?.takeIf { it < -1 }?.let { decode(it, value.toString()) }
    }.sortedBy { it.name.lowercase() }

    @JvmStatic fun find(context: Context, id: Int, manager: InputControlsManager): LayoutSet? {
        if (id >= -1) return null
        val raw = prefs(context).getString(id.toString(), null) ?: return null
        return decode(id, raw)?.available(manager.getProfiles(true).map { it.id }.toSet())
    }

    // A profile may also be linked deliberately from outside a set.
    @JvmStatic fun markMember(context: Context, id: Int) {
        prefs(context).edit().putBoolean("member_$id", true).apply()
    }

    @JvmStatic fun privateIds(context: Context, profiles: List<ControlsProfile>): Set<Int> {
        val store = prefs(context)
        val names = profiles.associate { it.id to it.name }
        return all(context).flatMap { set ->
            set.slots.mapNotNull { slot ->
                val key = "member_${slot.id}"
                // Earlier versions generated this name for new slots without storing ownership.
                if (!store.contains(key) && names[slot.id]?.startsWith(set.name + " · ") == true)
                    markMember(context, slot.id)
                slot.id.takeIf { store.getBoolean(key, false) }
            }
        }.toSet()
    }

    private fun write(context: Context, set: LayoutSet) {
        val members = JSONArray()
        set.slots.forEach { members.put(JSONObject().put("id", it.id).put("label", it.label)) }
        val raw = JSONObject().put("name", set.name).put("slots", members).toString()
        prefs(context).edit().putString(set.id.toString(), raw).apply()
    }

    @JvmStatic fun save(context: Context, set: LayoutSet) {
        require(set.valid())
        write(context, set)
    }

    fun newId(context: Context): Int {
        val store = prefs(context)
        val id = store.getInt("next", -2)
        store.edit().putInt("next", id - 1).apply()
        return id
    }

    fun remove(context: Context, id: Int) = prefs(context).edit().remove(id.toString()).apply()

    // A subsequently created profile may reuse a deleted numeric ID.
    @JvmStatic fun forgetProfile(context: Context, id: Int) {
        prefs(context).edit().remove("member_$id").apply()
        for (set in all(context)) if (set.slots.any { it.id == id }) {
            val remaining = set.slots.filterNot { it.id == id }
            if (remaining.size < 2) remove(context, set.id)
            else write(context, set.copy(slots = remaining))
        }
    }
}
