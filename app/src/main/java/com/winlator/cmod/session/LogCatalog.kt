package com.winlator.cmod.session

import android.content.Context
import com.winlator.cmod.core.EnvVars
import org.json.JSONArray
import org.json.JSONObject

/** The APK and YDC package the same catalog. Only declared key/value pairs may reach a guest. */
class LogCatalog private constructor(data: JSONObject) {
    class Entry(json: JSONObject, field: String) {
        val key = json.optString("key")
        val group = json.optString("group")
        val ru = json.getString("ru")
        val en = json.getString("en")
        val values = json.getJSONArray(field).let { array -> List(array.length()) { array.getString(it) } }
        fun label(russian: Boolean) = if (russian) ru else en
    }

    private fun JSONArray.entries(field: String) = List(length()) { Entry(getJSONObject(it), field) }
    val wine = data.getJSONArray("wine").entries("channels")
    val components = data.getJSONArray("components").entries("values")
    val channels = wine.flatMap { it.values }

    fun applyTo(env: EnvVars, logs: SessionLogs) {
        if (!logs.enabled || !logs.componentsEnabled) return
        val selected = SessionLogs.componentValues(logs.components)
        for (entry in components) {
            if (entry.group == "Logcat" || entry.key == PanvkMemory.SETTING ||
                entry.key == FrameDiagnostics.SETTING || entry.key == SessionLogs.XPLUS) continue
            val value = selected[entry.key] ?: continue
            if (value in entry.values) env.put(entry.key, value)
        }
    }

    companion object {
        @Volatile private var instance: LogCatalog? = null
        @JvmStatic fun get(context: Context): LogCatalog = instance ?: synchronized(this) {
            instance ?: context.assets.open("logging.json").bufferedReader().use {
                LogCatalog(JSONObject(it.readText())).also { catalog -> instance = catalog }
            }
        }
    }
}
