package com.winlator.cmod.contents

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Only package formats understood by the existing WCP and Vulkan wrapper installers. */
internal object ComponentFeed {
    data class Package(
        val type: String, val name: String, val url: String, val code: Int,
        val size: Long, val checksum: String, val targets: List<String>
    )

    private val wcp = Regex("""(?i)\.wcp(?:\.(?:xz|zst))?$""")
    private val wrapper = Regex("""(?i)\.(?:tzst|tar\.zst)$""")
    private val types = listOf("WOWBox64", "Box64", "FEXCore", "DXVK", "VKD3D", "Proton", "Wine")
    private val token = Regex("""(?i)(?:^|[^a-z0-9])(wowbox64|box64|fexcore|dxvk|vkd3d|proton|wine)(?![a-z])""")

    fun parse(body: String, category: String): List<Package> = runCatching {
        val root = if (body.trimStart().startsWith("{")) JSONObject(body).getJSONArray("wrappers") else JSONArray(body)
        val out = mutableListOf<Package>()
        fun add(o: JSONObject, github: Boolean) {
            val url = (if (github) o.optString("browser_download_url") else
                o.optString("remoteUrl").ifBlank { o.optString("url") }).trim()
            val uri = runCatching { URI(url) }.getOrNull() ?: return
            if (uri.scheme != "https" || uri.host.isNullOrEmpty() || uri.userInfo != null) return
            val file = uri.path.substringAfterLast('/')
            val type = when {
                category == "Wrapper" && wrapper.containsMatchIn(file) &&
                    !o.optString("id").contains("bcn-") -> "Wrapper"
                !wcp.containsMatchIn(file) -> return
                else -> {
                    val declared = o.optString("type").ifBlank { token.find(file)?.groupValues?.get(1).orEmpty() }
                    types.firstOrNull { it.equals(declared, true) } ?: return
                }
            }
            if (type != category && !(category == "wine" && type in listOf("Wine", "Proton"))) return
            val name = o.optString("verName").ifBlank { if (github) "" else o.optString("name") }
                .ifBlank { file.replace(if (type == "Wrapper") wrapper else wcp, "") }.trim()
            if (name.isBlank() || name.length > 200 || name.any { it.isISOControl() || it in "/\\;" }) return
            val targets = o.optJSONArray("gpuTargets") ?: JSONArray()
            out += Package(type, name, url, o.optInt("verCode", 0).coerceAtLeast(0),
                o.optLong("file_size", o.optLong("size", 0L)).coerceAtLeast(0),
                o.optString("file_checksum").uppercase(),
                (0 until targets.length()).map { targets.optString(it) }.filter { it.isNotBlank() && it != "all" })
        }
        for (i in 0 until root.length()) {
            val entry = root.optJSONObject(i) ?: continue
            val assets = entry.optJSONArray("assets")
            if (assets == null) add(entry, false)
            else if (!entry.optBoolean("draft")) {
                for (j in 0 until assets.length()) assets.optJSONObject(j)?.let { add(it, true) }
            }
        }
        out.distinctBy { it.url }
    }.getOrDefault(emptyList())
}
