package com.winlator.cmod.store

import android.content.Context
import com.winlator.cmod.container.Shortcut
import java.security.MessageDigest
import org.json.JSONObject

/** Presentation metadata for a shortcut, independent of the drive containing the game. */
internal object ShortcutMetadata {
    // Shared with artwork filenames so each executable keeps its data across shortcut renames.
    fun key(shortcut: Shortcut): String {
        val record = shortcut.recordId.ifBlank { "unidentified:${shortcut.file.absolutePath}" }
        val identity = listOf(record, shortcut.container.id, shortcut.path,
            shortcut.getExtra("steamAppId"), shortcut.getExtra("epicApp")).joinToString("\u0000")
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("shortcut_metadata", Context.MODE_PRIVATE)

    fun read(context: Context, shortcut: Shortcut, field: String): JSONObject? {
        if (shortcut.recordId.isBlank()) return null
        val data = preferences(context).getString("$field-${key(shortcut)}", null) ?: return null
        return runCatching { JSONObject(data) }.getOrNull()
    }

    fun write(context: Context, shortcut: Shortcut, field: String, data: JSONObject) {
        if (shortcut.recordId.isBlank()) return
        val preferences = preferences(context)
        val key = "$field-${key(shortcut)}"
        val encoded = data.toString()
        if (preferences.getString(key, null) != encoded) preferences.edit().putString(key, encoded).apply()
    }
}
