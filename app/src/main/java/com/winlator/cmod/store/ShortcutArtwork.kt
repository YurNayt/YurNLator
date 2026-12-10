package com.winlator.cmod.store

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import com.google.gson.GsonBuilder
import com.winlator.cmod.bigpicture.steamgrid.SteamGridDBApi
import com.winlator.cmod.bigpicture.steamgrid.SteamGridGridsResponse
import com.winlator.cmod.bigpicture.steamgrid.SteamGridGridsResponseDeserializer
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.container.ShortcutAssets
import com.winlator.cmod.core.GameTitleGuess
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.function.Consumer

/** Shared artwork for library cards, game details and Big Picture. */
object ShortcutArtwork {
    enum class Kind(val dimensions: String) {
        COVER("600x900"),
        BANNER("460x215"),
        DETAIL_BANNER("920x430"),
        DETAIL_CAPSULE("920x430"),
    }

    private const val DEFAULT_KEY = "0324c52513634547a7b32d6d323635d0"
    private val worker = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val requests = mutableMapOf<File, MutableList<Consumer<File?>>>()
    private val matches = ConcurrentHashMap<String, Int>()
    private val http = OkHttpClient()
    private val api = Retrofit.Builder()
        .baseUrl("https://www.steamgriddb.com/api/v2/")
        .client(http)
        .addConverterFactory(GsonConverterFactory.create(GsonBuilder()
            .registerTypeAdapter(SteamGridGridsResponse::class.java, SteamGridGridsResponseDeserializer())
            .create()))
        .build().create(SteamGridDBApi::class.java)

    @JvmStatic
    fun cached(context: Context, shortcut: Shortcut, kind: Kind): File? {
        return recordCover(shortcut, kind) ?: existingArtwork(context, artworkFile(context, shortcut, kind))
    }

    /** Delivers the file, or null, on the main thread. Concurrent views share downloads. */
    @JvmStatic
    fun request(context: Context, shortcut: Shortcut, kind: Kind, done: Consumer<File?>) {
        val app = context.applicationContext
        val file = artworkFile(app, shortcut, kind)
        val ready = recordCover(shortcut, kind) ?: existingArtwork(app, file)
        if (ready != null) {
            main.post { done.accept(ready) }
            return
        }
        synchronized(requests) {
            val existing = requests[file]
            if (existing != null) {
                existing.add(done)
                return
            }
            requests[file] = mutableListOf(done)
        }
        worker.execute {
            val result = runCatching {
                if (file.isFile) file else fetch(app, shortcut, kind, file)
            }.getOrNull()
            val callbacks = synchronized(requests) { requests.remove(file).orEmpty() }
            main.post { callbacks.forEach { it.accept(result) } }
        }
    }

    private fun recordCover(shortcut: Shortcut, kind: Kind): File? {
        if (kind != Kind.COVER) return null
        return shortcut.customCoverArtPath?.let(::File)?.takeIf(File::isFile)
            ?: ShortcutAssets.file(shortcut, ShortcutAssets.CACHED_COVER)?.takeIf(File::isFile)
    }

    @JvmStatic
    fun coverForClone(context: Context, shortcut: Shortcut): File? {
        val automatic = artworkFile(context, shortcut, Kind.COVER)
        return recordCover(shortcut, Kind.COVER) ?: automatic.takeIf(File::isFile)
            ?: File(context.cacheDir, "shortcut-artwork/${automatic.name}").takeIf(File::isFile)
    }

    private fun artworkFile(context: Context, shortcut: Shortcut, kind: Kind) =
        File(context.filesDir, "shortcut-artwork/${kind.name}-${ShortcutMetadata.key(shortcut)}.img")

    private fun existingArtwork(context: Context, file: File): File? {
        if (file.isFile) return file
        val old = File(context.cacheDir, "shortcut-artwork/${file.name}")
        if (old.isFile) {
            file.parentFile?.mkdirs()
            if (old.renameTo(file)) return file
        }
        return file.takeIf(File::isFile) ?: old.takeIf(File::isFile)
    }

    private fun fetch(context: Context, shortcut: Shortcut, kind: Kind, file: File): File? {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val customKey = if (prefs.getBoolean("enable_custom_api_key", false)) prefs.getString("custom_api_key", null) else null
        val auth = "Bearer " + (customKey?.takeIf(String::isNotBlank) ?: DEFAULT_KEY)
        val lookup = GameMetadata.artworkLookup(context, shortcut)
        file.parentFile?.mkdirs()
        val official = steamArtwork(lookup, kind)
        if (official != null && (kind == Kind.COVER || kind == Kind.DETAIL_BANNER)
            && runCatching { download(official, kind, file) }.getOrDefault(false)
        ) return file

        val grids = runCatching { gridUrls(auth, lookup, kind) }.getOrDefault(emptyList())
        for (url in grids) {
            if (runCatching { download(url, kind, file) }.getOrDefault(false)) return file
        }

        return when (kind) {
            Kind.COVER, Kind.DETAIL_BANNER -> null // Tried the official image first.
            else -> official?.let { url -> file.takeIf { download(url, kind, it) } }
        }
    }

    private fun steamArtwork(lookup: GameMetadata.ArtworkLookup, kind: Kind): String? {
        val steamId = lookup.steamId?.toString()
            ?: lookup.verifiedTitle?.let(SteamCatalog::artworkAppId)
            ?: lookup.officialFallbackQueries.mapNotNull(SteamCatalog::artworkAppId).distinct().singleOrNull()
            ?: return null
        return when (kind) {
            Kind.COVER -> SteamCatalog.portrait(steamId)
            Kind.BANNER -> SteamCatalog.header(steamId)
            Kind.DETAIL_BANNER -> "https://cdn.akamai.steamstatic.com/steam/apps/$steamId/library_hero.jpg"
            Kind.DETAIL_CAPSULE -> "https://cdn.akamai.steamstatic.com/steam/apps/$steamId/capsule_616x353.jpg"
        }
    }

    private fun gridUrls(auth: String, lookup: GameMetadata.ArtworkLookup, kind: Kind): List<String> {
        val bySteamId = lookup.steamId?.let {
            api.getGridsBySteamId(auth, it, null, kind.dimensions, "static").execute().body()?.data
        }
        val grids = bySteamId?.takeIf { it.isNotEmpty() } ?: run {
            val id = matchGame(auth, lookup) ?: return emptyList()
            api.getGridsByGameId(auth, id, null, kind.dimensions, "static").execute().body()?.data.orEmpty()
        }
        return grids.take(4).mapNotNull { it.url }
    }

    private fun download(url: String, kind: Kind, file: File): Boolean {
        val pending = File.createTempFile("download-", ".img", file.parentFile)
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.body ?: return false
                if (!response.isSuccessful) return false
                body.byteStream().use { input -> pending.outputStream().use { input.copyTo(it) } }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(pending.path, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            val acceptable = width > 0 && height > 0 && when (kind) {
                Kind.COVER -> width < height
                Kind.BANNER -> width.toLong() > height * 3L / 2
                Kind.DETAIL_BANNER -> width >= 920 && height >= 430 && width.toLong() > height * 3L / 2
                Kind.DETAIL_CAPSULE -> width >= 616 && height >= 300 && width.toLong() > height * 3L / 2
            }
            return acceptable && pending.renameTo(file)
        } finally {
            pending.delete()
        }
    }

    private fun matchGame(auth: String, lookup: GameMetadata.ArtworkLookup): Int? {
        for (query in lookup.queries) {
            val key = "${lookup.verifiedTitle != null}:$query"
            matches[key]?.let { return it }
            val results = api.searchGame(auth, query).execute().body()?.data.orEmpty()
            val id = if (lookup.verifiedTitle != null) {
                results.filter { GameTitleGuess.sameTitle(query, it.name.orEmpty()) }.map { it.id }.distinct().singleOrNull()
            } else {
                results.getOrNull(GameTitleGuess.best(query, results.map { it.name.orEmpty() }))?.id
            }
            if (id != null) {
                matches[key] = id
                return id
            }
        }
        return null
    }
}
