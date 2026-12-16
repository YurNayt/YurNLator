package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.LocalInstalls
import com.winlator.cmod.core.RemoteFetch
import com.winlator.cmod.core.TarCompressorUtils
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Vulkan wrappers (the ICD games talk to: libvulkan_wrapper + its icd json).
 *
 * - "builtin": the wrapper shipped in the APK (graphics_driver/wrapper.tzst).
 * - Others: .tzst archives in files/wrappers/, downloaded from the catalog (Bannerlator's
 *   wrappers.json, credited per author) or installed from the user's own file.
 * - A container / shortcut picks one with "wrapper=<id>" in its graphics driver config.
 *   All wrappers install as the same ICD, so the selected one is extracted over the
 *   image at launch, but only when it differs from the last one used.
 */
object WrapperManager {
    const val TYPE = "Wrapper"
    const val BUILTIN_ID = "builtin"
    const val CATALOG_URL = "https://raw.githubusercontent.com/The412Banner/winlator-contents/main/wrappers.json"
    private const val TAG = "WrapperManager"
    private const val MARKER = "usr/lib/.yurn-wrapper"

    /** Bumped on install / remove so open screens reload. */
    val revision = mutableIntStateOf(0)

    data class Installed(val id: String, val name: String, val author: String?, val targets: List<String>, val fromFile: Boolean)

    data class CatalogEntry(
        val id: String,
        val title: String,
        val author: String,
        val description: String,
        val url: String,
        val size: Long,
        val checksum: String,
        val targets: List<String>,
        val sourceId: String? = null
    )

    private fun dir(context: Context) = File(context.filesDir, "wrappers").apply { mkdirs() }
    private fun archive(context: Context, id: String) = File(dir(context), "$id.tzst")
    private fun meta(context: Context, id: String) = File(dir(context), "$id.json")

    /**
     * Wrappers bundled from Winlator Mali 1.2.1 (GunaCharanTeja), offered on the Mali / Universal
     * profiles: id -> (asset in graphics_driver/, name).
     */
    private val BUNDLED = linkedMapOf(
        "mali-wrapper" to ("wrapper-mali.tzst" to "Winlator Mali wrapper"),
        "mali-wrapper-1.1" to ("wrapper-mali-1.1.tzst" to "Winlator Mali wrapper 1.1"),
        "mali-wrapper-v2" to ("wrapper-mali-v2.tzst" to "Winlator Mali wrapper v2"),
        "mali-wrapper-leegao" to ("wrapper-mali-leegao.tzst" to "Wrapper (leegao)"),
        "mali-wrapper-gamenative" to ("wrapper-mali-gamenative.tzst" to "Wrapper (GameNative)"),
        // Newer GameNative build from testers: NieR: Automata on Dimensity 8400 with DXVK 2.4.1 gplasync.
        "mali-wrapper-gamenative-2" to ("wrapper-mali-gamenative-2.tzst" to "Wrapper (GameNative 2, DXVK 2.x)"),
        // From WinXclipse 0.9.6 (avavo, GPL-3.0), its universal / Exynos set.
        "wx-wrapper-default" to ("wrapper-wx-default.tzst" to "Wrapper-Default (WinXclipse)"),
        "wx-kirimu" to ("wrapper-wx-kirimu.tzst" to "Kirimu (own BCn)"),
        "wx-ludashi-2-4" to ("wrapper-wx-ld24.tzst" to "Ludashi 2.4"),
        "wx-ref4ik-v6" to ("wrapper-wx-ref4ik-v6.tzst" to "Ref4ik v6 (own BCn)"),
    )

    // Complete ICD bundles pinned to a release or commit. Keep available even if the mirror is offline.
    internal const val FRIST = "fristonerr-3.1.0"
    private const val GN = "https://raw.githubusercontent.com/utkarshdalal/GameNative/e06f297e228f3e58edbde6262a35533f1874a5bb/app/src/legacy/assets/graphics_driver/"
    private val maliDownloads = listOf(
        CatalogEntry(FRIST, "FristOneRR 3.1.0 (PanVK, own BCn)", "FristOneRR", "",
            "https://github.com/FristOneRR-Admin/FristOneRR-Wrapperv1/releases/download/v3.1.0/wrapper-fristonerr.tzst",
            3981564, "b61cab354a3400cab5ffcc6c4d9312062bc096777d1f9c08e851456a1355b69a", listOf("mali")),
        CatalogEntry("gn-e06f297-native", "GameNative (e06f297)", "GameNative", "",
            GN + "wrapper-gamenative.tzst", 1163691,
            "a6fb9e2948d4133cb603a9138ea2e422a6c462f834ef384a2a4fd2ab571e2557", listOf("mali")),
        CatalogEntry("gn-e06f297-v2", "GameNative v2 (e06f297)", "GameNative", "",
            GN + "wrapper-v2.tzst", 3781452,
            "afd8fed75006ed003f94d819af5fd7aa74c2477098e20a27b8f16aee021e8497", listOf("mali")),
        CatalogEntry("gn-e06f297-legacy", "GameNative Legacy (e06f297)", "GameNative", "",
            GN + "wrapper-legacy.tzst", 5886634,
            "c3b8a86451f3dec1b439d49b993207f471899c6b3f05dcf90225c5318e6d8981", listOf("mali"))
    )

    internal fun fristOneRrEntry() = maliDownloads.first { it.id == FRIST }

    /** Wrappers that decode BCn textures themselves: the shared BCn layer stays off with them. */
    @JvmStatic
    fun hasOwnBcn(id: String?) = id == FRIST || id == "wx-kirimu" || id == "wx-ref4ik-v6"

    /** The BCn layer build a wrapper is paired with by default ("current" otherwise). */
    @JvmStatic
    fun pairedBcn(id: String?) = if (id == "wx-wrapper-default") "july13" else "current"

    @JvmStatic
    fun isBundled(id: String?) = id != null && id in BUNDLED

    @JvmStatic
    fun installed(context: Context): List<Installed> {
        val list = arrayListOf(Installed(BUILTIN_ID, "Built-in wrapper", "Ludashi", emptyList(), false))
        if (com.winlator.cmod.core.GpuProfileManager.current(context) != com.winlator.cmod.core.GpuProfile.ADRENO) {
            BUNDLED.forEach { (id, v) -> list += Installed(id, v.second, if (id.startsWith("wx-")) "WinXclipse" else "Winlator Mali", listOf("Mali"), false) }
        }
        dir(context).listFiles { f -> f.name.endsWith(".tzst") }?.sortedBy { it.name }?.forEach { f ->
            val id = f.name.removeSuffix(".tzst")
            val m = runCatching { JSONObject(meta(context, id).readText()) }.getOrNull()
            list += Installed(
                id = id,
                name = m?.optString("name")?.takeIf { it.isNotBlank() } ?: id,
                author = m?.optString("author")?.takeIf { it.isNotBlank() },
                targets = m?.optJSONArray("targets")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                fromFile = m?.optBoolean("fromFile") == true
            )
        }
        return list
    }

    @JvmStatic
    fun isInstalled(context: Context, id: String) = id == BUILTIN_ID || isBundled(id) || archive(context, id).isFile

    @JvmStatic
    fun displayName(context: Context, id: String?): String {
        val clean = id?.takeIf { it.isNotBlank() } ?: BUILTIN_ID
        return installed(context).firstOrNull { it.id == clean }?.name ?: "Built-in wrapper"
    }

    /** Catalog entries. allowNetwork=false: saved copy only. BCn layers are not wrappers and are left out. */
    @JvmStatic
    fun catalog(context: Context, allowNetwork: Boolean = true): List<CatalogEntry> {
        val body = if (allowNetwork) RemoteFetch.get(context, CATALOG_URL) else RemoteFetch.cached(context, CATALOG_URL)
        val custom = DriverSources.custom(context).filter { it.category == TYPE }.flatMap { source ->
            DriverSources.packages(context, source, allowNetwork).map { pkg ->
                val key = java.util.UUID.nameUUIDFromBytes(pkg.url.toByteArray())
                CatalogEntry("custom-$key", pkg.name, source.name, "", pkg.url,
                    pkg.size, pkg.checksum, pkg.targets, source.id)
            }
        }
        if (body == null) return (maliDownloads + custom).distinctBy { it.url }
        val builtIn = runCatching {
            val root = JSONObject(body)
            val arr = root.optJSONArray("wrappers") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                if (id.isBlank() || id.contains("bcn-")) return@mapNotNull null
                val name = o.optString("name")
                // "WinlatorMali — leegao" -> author "WinlatorMali", title "leegao"
                val dash = name.indexOf(" — ")
                val author = if (dash > 0) name.substring(0, dash) else o.optString("author", "Other")
                val title = if (dash > 0) name.substring(dash + 3) else name
                val targets = o.optJSONArray("gpuTargets")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                CatalogEntry(
                    id = id, title = title, author = author,
                    description = o.optString("description"),
                    url = o.optString("url"),
                    size = o.optString("file_size").toLongOrNull() ?: 0L,
                    checksum = o.optString("file_checksum").uppercase(Locale.ENGLISH),
                    targets = targets.filter { it != "all" }
                )
            }
        }.getOrDefault(emptyList())
        return (maliDownloads + builtIn + custom).distinctBy { it.url }.distinctBy { it.id }
    }

    /** "mali,exynos" -> "Mali / Exynos only"; empty for wrappers that work everywhere. */
    @JvmStatic
    fun targetsLabel(targets: List<String>): String? =
        if (targets.isEmpty()) null
        else targets.joinToString(" / ") { it.replaceFirstChar { c -> c.uppercase() } } + " only"

    /** DownloadTracker key of a wrapper download (progress bar with pause / cancel). */
    @JvmStatic
    fun downloadKey(id: String) = "wrapper:$id"

    /** Returned by [download] when the user cancelled: nothing to report. */
    const val CANCELLED = ""

    /**
     * Downloads (with progress, pause / resume and cancel through DownloadTracker), checks size
     * and SHA-256 or MD5, installs. Returns an error message, [CANCELLED], or null on success.
     */
    fun download(context: Context, entry: CatalogEntry, progress: (Int) -> Unit = {}): String? {
        val tmp = File(context.cacheDir, "wrapper-${entry.id.hashCode().toUInt().toString(16)}.tzst")
        val key = downloadKey(entry.id)
        DownloadTracker.beginComponent(context, key, entry.title)
        try {
            if (!DownloadTracker.download(key, entry.url, tmp, expectedSize = entry.size)) return "Download failed"
            DownloadTracker.installing(key)
            progress(100)
            if (entry.size > 0 && tmp.length() != entry.size) return "Downloaded file has the wrong size"
            val md = MessageDigest.getInstance(if (entry.checksum.length == 64) "SHA-256" else "MD5")
            tmp.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            val hex = md.digest().joinToString("") { "%02X".format(it) }
            if (entry.checksum.isNotBlank() && !hex.equals(entry.checksum, ignoreCase = true)) return "Checksum mismatch, the file is damaged"
            if (!looksLikeZstd(tmp)) return "Not a .tzst wrapper archive"
            install(context, entry.id, tmp, entry.title, entry.author, entry.targets, fromFile = false)
            return null
        } catch (e: DownloadTracker.CancelledException) {
            return CANCELLED
        } catch (e: Exception) {
            Log.w(TAG, "Download failed", e)
            return "Download failed: ${e.message ?: "network error"}"
        } finally {
            tmp.delete()
            DownloadTracker.finish(key)
        }
    }

    /** Normalize local wrapper layouts to the same tar.zst used by bundled wrappers. */
    fun installFromFile(context: Context, uri: Uri): String? {
        val base = LocalArchive.name(context, uri)
        val fileId = "file-" + base.lowercase(Locale.ENGLISH)
        val tmp = File(context.cacheDir, "wrapper-import-${System.nanoTime()}.tzst")
        val dir = File(context.cacheDir, tmp.name + ".dir")
        val normalized = File(context.cacheDir, tmp.name + ".normalized")
        try {
            if (!dir.mkdir()) return null
            LocalArchive.extract(context, uri, dir)
            val output = normalized.resolve("usr")
            val gameScope = GameScopeWrapper.normalize(dir, output)
            val usr = if (gameScope != null) output else {
                val tree = dir.walkTopDown().filter { it.isDirectory && it.name == "usr" &&
                    it.resolve("lib").isDirectory }.singleOrNull() ?: return null
                if (tree.resolve("lib").walkTopDown().none { it.isFile && it.name.endsWith(".so") }) return null
                tree
            }
            TarCompressorUtils.compress(TarCompressorUtils.Type.ZSTD, usr, tmp, 3)
            if (!looksLikeZstd(tmp)) return null
            val id = gameScope ?: fileId
            val title = if (gameScope != null) "GameScopeV2 (X11) · ${id.takeLast(6)}" else base
            install(context, id, tmp, title, gameScope?.let { "GameHub" }, emptyList(), fromFile = true)
            LocalInstalls.mark(context, TYPE, id)
            return id
        } catch (e: Exception) {
            Log.w(TAG, "Import failed", e)
            return null
        } finally {
            FileUtils.delete(normalized)
            FileUtils.delete(dir)
            tmp.delete()
        }
    }

    private fun install(context: Context, id: String, file: File, name: String, author: String?, targets: List<String>, fromFile: Boolean) {
        val dst = archive(context, id)
        file.copyTo(dst, overwrite = true)
        val m = JSONObject().put("name", name).put("fromFile", fromFile).put("targets", JSONArray(targets))
        if (author != null) m.put("author", author)
        meta(context, id).writeText(m.toString())
        revision.intValue++
    }

    @JvmStatic
    fun remove(context: Context, id: String) {
        if (id == BUILTIN_ID || isBundled(id)) return
        archive(context, id).delete()
        meta(context, id).delete()
        LocalInstalls.forget(context, LocalInstalls.key(TYPE, id))
        revision.intValue++
    }

    /**
     * Called at launch, after the image's graphics runtime is in place. Extracts the
     * selected wrapper over the image when it differs from the one used last time.
     * [builtinJustExtracted]: the launch already unpacked the built-in wrapper.
     */
    @JvmStatic
    fun applySelected(context: Context, rootDir: File, selectedId: String?, builtinJustExtracted: Boolean) {
        var id = selectedId?.takeIf { it.isNotBlank() } ?: BUILTIN_ID
        if (id != BUILTIN_ID && !isBundled(id) && !archive(context, id).isFile) {
            Log.w(TAG, "Wrapper $id is not installed, using the built-in one")
            id = BUILTIN_ID
        }
        val marker = File(rootDir, MARKER)
        val current = if (builtinJustExtracted) BUILTIN_ID else runCatching { marker.readText().trim() }.getOrDefault(BUILTIN_ID)
        val repair = id.startsWith(GameScopeWrapper.PREFIX) &&
            (!rootDir.resolve("usr/lib/" + GameScopeWrapper.LIBRARY).isFile ||
             !rootDir.resolve("usr/lib/" + GameScopeWrapper.COMPAT).isFile ||
             !rootDir.resolve("usr/" + GameScopeWrapper.ICD).isFile)
        if (current == id && !repair) {
            if (builtinJustExtracted) FileUtils.writeString(marker, id)
            return
        }
        Log.d(TAG, "Switching wrapper $current -> $id")
        // Archives packed on macOS may carry ._* / .DS_Store files: keep them out of the image.
        val skipMacMetadata = com.winlator.cmod.core.OnExtractFileListener { f, _ ->
            if (f.name.startsWith("._") || f.name == ".DS_Store") null else f
        }
        val ok = if (id == BUILTIN_ID) {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, "graphics_driver/wrapper.tzst", rootDir, skipMacMetadata)
        } else if (isBundled(id)) {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, "graphics_driver/" + BUNDLED.getValue(id).first, rootDir, skipMacMetadata)
        } else {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive(context, id), rootDir, skipMacMetadata)
        }
        if (ok) FileUtils.writeString(marker, id) else Log.w(TAG, "Extracting wrapper $id failed")
    }

    /** Only the active X11 ICD consumes this path. System uses GameScope's default selection. */
    @JvmStatic
    fun configureGameScope(rootDir: File, selectedId: String?, env: com.winlator.cmod.core.EnvVars) {
        if (selectedId == null || !selectedId.startsWith(GameScopeWrapper.PREFIX)) return
        if (runCatching { File(rootDir, MARKER).readText().trim() }.getOrNull() != selectedId) return
        val icd = rootDir.resolve("usr/" + GameScopeWrapper.ICD)
        if (!icd.isFile) return
        env.put("VK_ICD_FILENAMES", icd.absolutePath)
        val dir = env.get("ADRENOTOOLS_DRIVER_PATH")
        val name = env.get("ADRENOTOOLS_DRIVER_NAME")
        if (dir.isNotEmpty() && name.isNotEmpty()) {
            val driver = File(dir, name)
            if (driver.isFile) env.put("GAMESCOPE_DRIVER_PATH", driver.absolutePath)
            else Log.w(TAG, "Missing GameScope driver: $driver")
        }
    }

    private fun looksLikeZstd(file: File): Boolean = runCatching {
        file.inputStream().use { s ->
            val b = ByteArray(4)
            s.read(b) == 4 && b[0] == 0x28.toByte() && b[1] == 0xB5.toByte() && b[2] == 0x2F.toByte() && b[3] == 0xFD.toByte()
        }
    }.getOrDefault(false)

}
