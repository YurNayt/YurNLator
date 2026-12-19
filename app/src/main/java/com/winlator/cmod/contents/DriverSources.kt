package com.winlator.cmod.contents

import com.winlator.cmod.core.Adreno850
import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Where a driver author's list comes from. */
sealed class DriverFeed {
    /** GitHub releases of owner/repo: every .zip asset is a driver. */
    data class Github(val owner: String, val repo: String) : DriverFeed() {
        val apiUrl get() = "https://api.github.com/repos/$owner/$repo/releases"
        override fun describe() = "github.com/$owner/$repo"
    }

    /** A JSON array of {"verName": "...", "remoteUrl": "...zip"} (Bannerlator / Winlator contents format). */
    data class Json(val url: String) : DriverFeed() {
        override fun describe() = url
    }

    abstract fun describe(): String
}

/** A driver author: one or more feeds under one name, shown as one group. */
data class DriverSource(
    val id: String,
    val name: String,
    val feeds: List<DriverFeed>,
    val note: String = "",
    val builtIn: Boolean = false,
    /** GPU the drivers are for: "adreno" (Turnip, Qualcomm), "mali" (PanVK), "xclipse" (RADV), null = any / unknown. */
    val gpu: String? = null,
    /** Mali models the author's builds are tested on ("g57", "g615"…); empty = not specified. */
    val models: List<String> = emptyList(),
    val category: String = "AdrenoTools"
)

/**
 * Driver authors, like Bannerlator's driver sources: built-in authors plus custom ones
 * (GitHub owner/repo or a JSON link) that can be added and removed. The download screen
 * shows them as a horizontal author selector above the driver list.
 */
object DriverSources {
    private const val KEY_CUSTOM = "yurn_driver_sources_custom"
    private const val NIGHTLIES = "https://raw.githubusercontent.com/The412Banner/Nightlies/refs/heads/main"

    @JvmField
    val BUILT_IN: List<DriverSource> = listOf(
        DriverSource(Adreno850.SOURCE, "DD Turnip (DroidDeck)", listOf(DriverFeed.Github("Droid-Deck", "Drivers")),
            "DD Turnip for Android emulators", true, "adreno"),
        DriverSource("builtin:stevenmxz", "StevenMXZ", listOf(DriverFeed.Github("StevenMXZ", "freedreno_turnip-CI")),
            "Turnip builds, Ludashi's default", true, "adreno"),
        DriverSource("builtin:whitebelyash", "whitebelyash", listOf(DriverFeed.Github("whitebelyash", "AdrenoToolsDrivers")),
            "Mainline Turnip sync builds", true, "adreno"),
        DriverSource("builtin:weab-chan", "Weab-Chan", listOf(DriverFeed.Github("Weab-chan", "freedreno_turnip-CI")),
            "Turnip CI builds", true, "adreno"),
        DriverSource("builtin:kimchi", "K11MCH1 (Kimchi)", listOf(DriverFeed.Json("$NIGHTLIES/kimchi_drivers.json")),
            "Qualcomm proprietary and Turnip builds", true, "adreno"),
        DriverSource("builtin:mtr", "MTR / WinNative", listOf(
            DriverFeed.Json("$NIGHTLIES/mtr_drivers.json"),
            DriverFeed.Github("WinNative-Emu", "Drivers")
        ), "Turnip MTR builds", true, "adreno"),
        DriverSource("builtin:banners-turnip", "Banners-Turnip", listOf(DriverFeed.Json("$NIGHTLIES/banners-turnip_drivers.json")),
            "Bannerlator's Turnip builds", true, "adreno"),
        DriverSource("builtin:rutabaga", "Rutabaga", listOf(DriverFeed.Json("$NIGHTLIES/rutabaga_drivers.json")),
            "Rutabaga builds", true, "adreno"),
        // PanVK (open-source Mesa Vulkan for Mali, kbase backend), as listed by Winlator Mali+.
        // Experimental: the System driver stays the safe choice on Mali.
        DriverSource(PanVkTargets.FAUX_SOURCE, "PanVK · faux123", listOf(DriverFeed.Github("faux123", "panvk-faux123-driver-ace")),
            "PanVK for Mali", true, "mali", PanVkTargets.fauxModels),
        DriverSource("builtin:panvk-zenithblue", "PanVK · zenithblue", listOf(DriverFeed.Github("zenithblue-oss", "panvk-kbase-android")),
            "Mali PanVK: G57, G615, G710, G715, G720", true, "mali", PanVkTargets.models.keys.filterNot { it == "g71" }),
        DriverSource("builtin:panvk-gunacharanteja", "PanVK · GunaCharanTeja", listOf(DriverFeed.Github("GunaCharanTeja", "panvk-kbase-android")),
            "Mali PanVK: G615 MC2", true, "mali", listOf("g615")),
        DriverSource("builtin:panvk-frist", "PanVK · FristOneRR", listOf(DriverFeed.Github("FristOneRR", "FristOneRR-Panvk-Driver")),
            "Mali PanVK: G57 MC2 (Helio G99, Galaxy A15)", true, "mali", listOf("g57")),
        DriverSource("builtin:panvk-noysz", "PanVK · Noysz", listOf(DriverFeed.Github("Noysz", "panvk-g99-jm")),
            "Mali PanVK: G57 MC2 / Helio G99, experimental", true, "mali", listOf("g57")),
        // Mesa RADV ported to Samsung Xclipse (MIT, JimVulkan): the open AMD driver instead of
        // Samsung's own. The glibc (Linux) build in the same releases is skipped by the catalog.
        DriverSource("builtin:radv-jimvulkan", "RADV · JimVulkan", listOf(DriverFeed.Github("JimVulkan", "radv-xclipse")),
            "Samsung Xclipse 920, 530, 940, 540, 550, 950, 960 (Mesa RADV)", true, "xclipse"),
    )

    /** Bumped on every change, so open screens reload their driver lists. */
    val revision = mutableIntStateOf(0)

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    @JvmStatic
    @Synchronized
    fun custom(context: Context): List<DriverSource> {
        val raw = prefs(context).getString(KEY_CUSTOM, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val usedIds = hashSetOf<String>()
            var migrated = false
            val sources = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                val feed = when (o.optString("type")) {
                    "github" -> DriverFeed.Github(o.optString("owner").trim(), o.optString("repo").trim())
                    "json" -> DriverFeed.Json(o.optString("url").trim())
                    else -> null
                }
                if (name.isEmpty() || feed == null) return@mapNotNull null
                var id = o.optString("id")
                if (!id.startsWith("custom:") || id == "custom:" || !usedIds.add(id)) {
                    do { id = newCustomId() } while (!usedIds.add(id))
                    o.put("id", id)
                    migrated = true
                }
                DriverSource(id, name, listOf(feed), category = o.optString("category", "AdrenoTools"))
            }
            if (migrated) prefs(context).edit().putString(KEY_CUSTOM, array.toString()).apply()
            sources
        }.getOrDefault(emptyList())
    }

    @JvmStatic
    fun all(context: Context): List<DriverSource> = BUILT_IN + custom(context)

    /**
     * Authors shown for the active GPU profile: Mali hides Turnip / Qualcomm authors, and
     * Adreno hides PanVK. Custom authors are always shown.
     */
    @JvmStatic
    fun forProfile(context: Context): List<DriverSource> {
        val profile = com.winlator.cmod.core.GpuProfileManager.current(context)
        return all(context).filter { it.category == "AdrenoTools" && fitsProfile(context, it, profile) }
    }

    /**
     * PanVK authors whose builds were tested on this phone's Mali model come first ("Mali-G57 MC2"
     * -> "g57"); a build for another Mali generation often crashes or hangs (testers: G615 builds
     * crash on G57).
     */
    @JvmStatic
    fun sortForGpu(context: Context, sources: List<DriverSource>): List<DriverSource> {
        val renderer = com.winlator.cmod.core.GpuProfileManager.detect(context).renderer.lowercase()
        if (renderer.contains("xclipse")) return sources.sortedBy { if (it.gpu == "xclipse") 0 else 1 }
        val model = PanVkTargets.model(renderer) ?: return sources
        return sources.sortedBy { if (it.models.isEmpty()) 1 else if (model in it.models) 0 else 2 }
    }

    @JvmStatic
    fun fitsProfile(context: Context, source: DriverSource, profile: com.winlator.cmod.core.GpuProfile =
        com.winlator.cmod.core.GpuProfileManager.current(context)): Boolean =
        if (source.gpu == "xclipse") profile == com.winlator.cmod.core.GpuProfile.UNIVERSAL || isXclipse(context)
        else when (profile) {
        com.winlator.cmod.core.GpuProfile.ADRENO -> source.gpu != "mali"
        com.winlator.cmod.core.GpuProfile.MALI -> source.gpu != "adreno"
        else -> true
    }

    /** This phone's GPU is a Samsung Xclipse. */
    @JvmStatic
    fun isXclipse(context: Context): Boolean =
        com.winlator.cmod.core.GpuProfileManager.detect(context).renderer.contains("xclipse", ignoreCase = true)

    internal fun packages(context: Context, source: DriverSource, online: Boolean): List<ComponentFeed.Package> {
        val feed = source.feeds.first()
        val urls = when (feed) {
            is DriverFeed.Json -> listOf(feed.url)
            is DriverFeed.Github -> {
                val file = if (source.category == "Wrapper") "wrappers.json" else "contents.json"
                listOf("https://raw.githubusercontent.com/${feed.owner}/${feed.repo}/HEAD/$file", feed.apiUrl)
            }
        }
        for (url in urls) {
            val body = if (online) com.winlator.cmod.core.RemoteFetch.get(context, url)
                else com.winlator.cmod.core.RemoteFetch.cached(context, url)
            val entries = ComponentFeed.parse(body ?: continue, source.category)
            if (entries.isNotEmpty()) return entries
        }
        return emptyList()
    }

    private fun newCustomId() = "custom:${UUID.randomUUID()}"

    /** Creates or edits a source and returns its stable ID and current label. */
    @Synchronized
    fun saveCustom(context: Context, id: String?, name: String, feed: DriverFeed, category: String = "AdrenoTools"): Result<DriverSource> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Enter a name"))
        val custom = custom(context)
        val index = if (id == null) -1 else custom.indexOfFirst { it.id == id }
        if (id != null && index < 0) return Result.failure(IllegalArgumentException("Source no longer exists"))
        if ((BUILT_IN + custom).any { it.category == category && it.id != id && it.name.equals(clean, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("This name is already used"))
        }
        val source = DriverSource(id ?: newCustomId(), clean, listOf(feed), category = category)
        val updated = custom.toMutableList()
        if (index >= 0) updated[index] = source else updated.add(source)
        save(context, updated)
        return Result.success(source)
    }

    @Synchronized
    fun removeCustom(context: Context, id: String) {
        val sources = custom(context)
        val remaining = sources.filterNot { it.id == id }
        if (remaining.size != sources.size) save(context, remaining)
    }

    private fun save(context: Context, list: List<DriverSource>) {
        val array = JSONArray()
        list.forEach { s ->
            val o = JSONObject().put("id", s.id).put("name", s.name).put("category", s.category)
            when (val f = s.feeds.first()) {
                is DriverFeed.Github -> o.put("type", "github").put("owner", f.owner).put("repo", f.repo)
                is DriverFeed.Json -> o.put("type", "json").put("url", f.url)
            }
            array.put(o)
        }
        prefs(context).edit().putString(KEY_CUSTOM, array.toString()).apply()
        revision.intValue++
    }

    /**
     * Understands what people paste: "owner/repo", "github.com/owner/repo",
     * "https://github.com/owner/repo/releases" or a JSON link.
     */
    fun parseFeed(input: String): DriverFeed? {
        val t = input.trim().removeSuffix("/")
        if (t.isEmpty()) return null
        if (t.startsWith("http")) {
            val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
            if (uri.host == "github.com" && "/blob/" in uri.path && uri.path.endsWith(".json"))
                return DriverFeed.Json("https://raw.githubusercontent.com" + uri.rawPath.replaceFirst("/blob/", "/"))
            if (uri.host !in setOf("github.com", "api.github.com")) return DriverFeed.Json(t)
        }
        val path = t.substringAfter("github.com/", t)
            .removePrefix("repos/")
            .split('/')
            .filter { it.isNotBlank() }
        return if (path.size >= 2 && path.take(2).all { it.matches(Regex("[a-zA-Z0-9_.-]+")) && it !in setOf(".", "..") }) DriverFeed.Github(path[0], path[1]) else null
    }
}
