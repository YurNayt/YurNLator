package com.winlator.cmod.community

import android.content.Context
import android.net.Uri
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.util.Base64
import androidx.preference.PreferenceManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * The public preset library (github.com/YurNayt/YurNLator, branch "presets").
 *
 * Reading needs no account: the index and the preset files are plain files on that branch.
 * Publishing goes one of two ways:
 *  - through the upload service named in the branch's config.json ("upload_url"), when one is
 *    set up: anonymous, from inside the app;
 *  - otherwise as a GitHub issue the user submits in the browser (a GitHub account is needed).
 * Either way a GitHub Action checks the preset, adds it to the library and keeps the issue as the
 * preset's page: 👍 on it are the preset's likes, comments are the reviews.
 *
 * Every call here is blocking: run it on Dispatchers.IO.
 */
object PresetHub {
    const val REPO = "YurNayt/YurNLator"
    private const val RAW = "https://raw.githubusercontent.com/$REPO/presets/"
    private const val PREFS_MINE = "community_presets_mine"
    private const val KEY_AUTHOR = "community_presets_author"

    data class IndexEntry(
        val id: String,
        val game: String,
        val gameKey: String,
        val exe: String,
        val title: String,
        val author: String,
        val device: String,
        val soc: String,
        val gpu: String,
        val created: Long,
        val issue: Int,
        val likes: Int,
        val comments: Int,
        val appVersion: String,
        /** Name of the on-screen controls the preset carries, "" when none. */
        val controls: String = "",
        /** False for a controls-only preset. */
        val hasSettings: Boolean = true,
    ) {
        val hardware: String get() = listOf(gpu, soc).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private fun cacheDir(context: Context) = File(context.filesDir, "community_presets").apply { mkdirs() }

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use {
            if (it.isSuccessful) it.body?.string() else null
        }
    }.getOrNull()

    /** The library index; a fresh copy when [refresh] or the saved one is older than 10 minutes. */
    fun index(context: Context, refresh: Boolean = false): List<IndexEntry>? {
        val file = File(cacheDir(context), "index.json")
        val fresh = file.isFile && System.currentTimeMillis() - file.lastModified() < 10 * 60_000L
        var body: String? = null
        if (refresh || !fresh) {
            body = get(RAW + "index.json?t=" + System.currentTimeMillis() / 60_000)
            if (body != null && runCatching { JSONObject(body) }.isSuccess) runCatching { file.writeText(body) }
            else body = null
        }
        if (body == null && file.isFile) body = runCatching { file.readText() }.getOrNull()
        body ?: return null
        return runCatching { parseIndex(JSONObject(body)) }.getOrNull()
    }

    private fun parseIndex(root: JSONObject): List<IndexEntry> {
        val arr = root.optJSONArray("presets") ?: JSONArray()
        val out = ArrayList<IndexEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").filter { it.isLetterOrDigit() }
            if (id.isEmpty()) continue
            out += IndexEntry(
                id = id,
                game = o.optString("game"),
                gameKey = o.optString("game_key").ifEmpty { CommunityPreset.gameKey(o.optString("game")) },
                exe = o.optString("exe").lowercase(),
                title = o.optString("title"),
                author = o.optString("author"),
                device = o.optString("device"),
                soc = o.optString("soc"),
                gpu = o.optString("gpu"),
                created = o.optLong("created"),
                issue = o.optInt("issue"),
                likes = o.optInt("likes"),
                comments = o.optInt("comments"),
                appVersion = o.optString("app_version"),
                controls = o.optString("controls"),
                hasSettings = o.optBoolean("has_settings", true),
            )
        }
        return out
    }

    /** Presets for this game: same exe, or the same name once punctuation is ignored. */
    fun forGame(all: List<IndexEntry>, name: String, exe: String): List<IndexEntry> {
        val key = CommunityPreset.gameKey(name)
        val exeKey = exe.lowercase()
        return all.filter {
            (exeKey.isNotBlank() && it.exe == exeKey) || (key.isNotBlank() && it.gameKey == key)
        }
    }

    /** Same SoC first, then the same GPU, then likes, then newest. */
    fun rank(list: List<IndexEntry>, soc: String, gpu: String): List<IndexEntry> = list.sortedWith(
        compareByDescending<IndexEntry> { soc.isNotBlank() && it.soc.equals(soc, true) }
            .thenByDescending { gpu.isNotBlank() && it.gpu.equals(gpu, true) }
            .thenByDescending { it.likes }
            .thenByDescending { it.created }
    )

    fun fetch(context: Context, entry: IndexEntry): CommunityPreset? {
        val file = File(cacheDir(context), "p_${entry.id}.json")
        val body = get(RAW + "p/${entry.id}.json") ?: file.takeIf { it.isFile }?.readText() ?: return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        runCatching { file.writeText(body) }
        return CommunityPreset.parse(json, entry.issue, entry.likes, entry.comments)
    }

    fun issueUrl(issue: Int) = "https://github.com/$REPO/issues/$issue"

    // ── publishing ──────────────────────────────────────────────────────────────────────────

    fun serviceUrl(context: Context): String? = uploadUrl(context)

    private const val DEFAULT_SERVICE = "https://yurnlator-preset.nikanchuk-yura.workers.dev"
    @Volatile private var service: Pair<Long, String>? = null

    private fun uploadUrl(context: Context): String {
        val now = System.currentTimeMillis()
        service?.let { (time, url) -> if (now - time in 0L until 600_000L) return url }
        val file = File(cacheDir(context), "config.json")
        fun parse(body: String?) = body?.let { runCatching {
            JSONObject(it).optString("upload_url").trim().toHttpUrlOrNull()
                ?.takeIf { u -> u.isHttps }?.toString()?.trimEnd('/')
        }.getOrNull() }
        val fetched = runCatching {
            val request = Request.Builder().url(RAW + "config.json?t=" + now / 600_000).build()
            http.newCall(request).apply { timeout().timeout(3, TimeUnit.SECONDS) }
                .execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull()
        val url = parse(fetched)?.also { runCatching { file.writeText(fetched.orEmpty()) } }
            ?: parse(runCatching { file.readText() }.getOrNull()) ?: DEFAULT_SERVICE
        service = now to url
        return url
    }

    fun savedAuthor(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_AUTHOR, "").orEmpty()

    fun saveAuthor(context: Context, name: String) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY_AUTHOR, name.trim()).apply()

    /** The delete token of a preset published from this phone, or null. */
    fun myToken(context: Context, id: String): String? =
        context.getSharedPreferences(PREFS_MINE, Context.MODE_PRIVATE).getString(id, null)

    fun rememberMine(context: Context, id: String, token: String) =
        context.getSharedPreferences(PREFS_MINE, Context.MODE_PRIVATE).edit().putString(id, token).apply()

    fun forgetMine(context: Context, id: String) =
        context.getSharedPreferences(PREFS_MINE, Context.MODE_PRIVATE).edit().remove(id).apply()

    fun myIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_MINE, Context.MODE_PRIVATE).all.keys

    /** The preset packed for an issue body: gzip + base64, so it survives copy / paste and fits in a link. */
    fun pack(preset: CommunityPreset): String {
        val bytes = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(preset.toJson().toString().toByteArray()) }
        }.toByteArray()
        return Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(76).joinToString("\n")
    }

    private fun issueBody(preset: CommunityPreset): String = buildString {
        appendLine("<!-- yurnlator-preset v1 · do not edit the block below -->")
        appendLine("**Game:** ${preset.game}" + if (preset.exe.isNotBlank()) " (`${preset.exe}`)" else "")
        appendLine("**Preset:** ${preset.title.ifBlank { "—" }}")
        appendLine("**Author:** ${preset.author.ifBlank { "anonymous" }}")
        appendLine("**Device:** ${preset.deviceModel} · ${preset.hardware}")
        val r = preset.requires
        appendLine("**Uses:** " + listOf(r.wineLabel.ifBlank { r.wine }, r.dxvk.takeIf { it.isNotBlank() }?.let { "DXVK $it" },
            r.vkd3d.takeIf { it.isNotBlank() }?.let { "VKD3D $it" }, r.driverLabel.takeIf { it.isNotBlank() })
            .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" })
        if (preset.controls != null) appendLine("**On-screen controls:** ${preset.controlsName} (${preset.controlsElements} elements)")
        if (preset.notes.isNotBlank()) { appendLine(); appendLine(preset.notes) }
        appendLine()
        appendLine("```yurnlator-preset")
        appendLine(pack(preset))
        appendLine("```")
    }

    private fun issueTitle(preset: CommunityPreset) =
        "[preset] ${preset.game.take(60)}" + (preset.title.takeIf { it.isNotBlank() }?.let { " — ${it.take(60)}" } ?: "")

    sealed class Publish {
        /** Accepted by the service for validation. */
        data class Sent(val issue: Int) : Publish()
        data class Failed(val reason: String, val url: String? = null, val retry: Boolean = true) : Publish()
    }

    private fun submit(context: Context, title: String, body: String): Publish {
        val url = ("https://github.com/$REPO/issues/new?title=" + Uri.encode(title) +
            "&body=" + Uri.encode(body)).takeIf { it.length <= 7800 }
        if (body.length > 12000) return Publish.Failed(uiStr(R.string.pre_too_large), retry = false)
        val payload = JSONObject().put("title", title).put("body", body).toString()
        // A lost response can still mean the issue exists. Retry only on explicit request.
        return try {
            val request = Request.Builder().url(uploadUrl(context) + "/upload")
                .post(payload.toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                val result = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull()
                when {
                    response.isSuccessful && result?.optBoolean("ok") == true -> Publish.Sent(result.optInt("issue"))
                    response.code == 429 -> Publish.Failed(uiStr(R.string.pre_rate), url, false)
                    response.code == 413 -> Publish.Failed(uiStr(R.string.pre_too_large), retry = false)
                    response.code == 400 -> Publish.Failed(uiStr(R.string.pre_invalid), retry = false)
                    else -> Publish.Failed(uiStr(R.string.pre_server, response.code), url)
                }
            }
        } catch (_: java.io.IOException) {
            Publish.Failed(uiStr(R.string.pre_network), url)
        }
    }

    fun publish(context: Context, preset: CommunityPreset, token: String): Publish {
        rememberMine(context, preset.id, token)
        if (preset.toJson().toString().toByteArray().size > 256 * 1024)
            return Publish.Failed(uiStr(R.string.pre_too_large), retry = false)
        return submit(context, issueTitle(preset), issueBody(preset))
    }

    fun delete(context: Context, id: String): Publish {
        val token = myToken(context, id) ?: return Publish.Failed(uiStr(R.string.pre_not_owner), retry = false)
        val body = "<!-- yurnlator-preset-delete -->\nid: $id\ntoken: $token\n"
        return submit(context, "[preset-delete] $id", body).also {
            if (it is Publish.Sent) forgetMine(context, id)
        }
    }

    // ── likes and comments (the presets service; null / empty when it isn't set up) ─────────

    data class Social(val likes: Int, val comments: Int, val liked: Boolean)
    data class Comment(val id: Long, val name: String, val hw: String, val text: String, val created: Long, val mine: Boolean)

    /** A random id for this install: one like per phone, and "you" on your own comments. */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_MINE + "_device", Context.MODE_PRIVATE)
        prefs.getString("id", null)?.let { return it }
        val id = CommunityPreset.newToken()
        prefs.edit().putString("id", id).apply()
        return id
    }

    private fun myTag(context: Context): String = CommunityPreset.sha256("yurn:" + deviceId(context)).take(12)

    private fun post(url: String, body: JSONObject): JSONObject? = runCatching {
        http.newCall(Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build())
            .execute().use { r -> r.body?.string()?.let { JSONObject(it) } }
    }.getOrNull()

    /** Likes / comments from the service for [ids], or null when there is no service or it's unreachable. */
    fun social(context: Context, ids: List<String>): Map<String, Social>? {
        val service = uploadUrl(context)
        val out = HashMap<String, Social>()
        for (chunk in ids.distinct().chunked(150)) {
            val body = get("$service/social?ids=" + chunk.joinToString(",") + "&device=" + deviceId(context)) ?: return out.ifEmpty { null }
            val o = runCatching { JSONObject(body) }.getOrNull() ?: continue
            o.keys().forEach { k -> o.optJSONObject(k)?.let { out[k] = Social(it.optInt("likes"), it.optInt("comments"), it.optBoolean("liked")) } }
        }
        return out
    }

    /** Toggles this phone's like; the new (likes, liked), or null on failure. */
    fun toggleLike(context: Context, id: String): Pair<Int, Boolean>? {
        val service = uploadUrl(context)
        val r = post("$service/like", JSONObject().put("id", id).put("device", deviceId(context))) ?: return null
        return if (r.optBoolean("ok")) r.optInt("likes") to r.optBoolean("liked") else null
    }

    fun comments(context: Context, id: String): List<Comment>? {
        val service = uploadUrl(context)
        val body = get("$service/comments?id=$id") ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val tag = myTag(context)
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseComment(it, tag) } }
    }

    private fun parseComment(o: JSONObject, tag: String) = Comment(
        o.optLong("id"), o.optString("name"), o.optString("hw"), o.optString("text"), o.optLong("created"), o.optString("tag") == tag
    )

    /** Posts a comment; the stored comment, or an error message. */
    fun postComment(context: Context, id: String, name: String, text: String, hw: String): Pair<Comment?, String?> {
        val service = uploadUrl(context)
        val r = post("$service/comment", JSONObject().put("id", id).put("device", deviceId(context))
            .put("name", name.trim().take(40)).put("text", text.trim().take(1000)).put("hw", hw.take(80)))
            ?: return null to "No connection"
        if (!r.optBoolean("ok")) return null to if (r.optString("error") == "rate_limited") "Too many comments, try later" else "Not sent"
        return r.optJSONObject("comment")?.let { parseComment(it, myTag(context)) } to null
    }

    /** A preset as a file / text anyone can import (also offline: Telegram, Discord…). */
    fun exportText(preset: CommunityPreset): String = preset.toJson().toString(2)

    /** Reads a shared preset: the JSON file, or an issue body with the packed block. */
    fun importText(text: String): CommunityPreset? {
        if (text.length > 512 * 1024) return null
        runCatching { CommunityPreset.parse(JSONObject(text.trim())) }.getOrNull()?.let { return it }
        val block = Regex("```yurnlator-preset\\s+([A-Za-z0-9+/=\\s]+)```").find(text)?.groupValues?.get(1) ?: return null
        return runCatching {
            val raw = Base64.decode(block.replace(Regex("\\s"), ""), Base64.DEFAULT)
            val json = java.util.zip.GZIPInputStream(raw.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
            CommunityPreset.parse(JSONObject(json))
        }.getOrNull()
    }
}
