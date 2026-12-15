package com.winlator.cmod.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import com.winlator.cmod.BuildConfig
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * App updates from the GitHub releases of YurNLator. Stable: the latest published release
 * (v1.0.0, v1.1.0…); test builds: the rolling "dev" release of YurNLator_test_build. The APK of the same variant as
 * the installed one is downloaded (standard, antutu…: each is its own app), with pause /
 * resume / cancel through [DownloadTracker], and handed to Android's package installer.
 */
object AppUpdater {
    const val REPO = "YurNayt/YurNLator"
    /** Test builds: their own public repository, so REPO's releases page shows main versions only. */
    const val DEV_REPO = "YurNayt/YurNLator_test_build"
    const val DOWNLOAD_KEY = "app-update"
    private const val PREF_DEV = "yurn_update_dev_builds"

    data class Update(
        /** What to show: "v0.2.0" or "dev 230". */
        val version: String,
        val url: String,
        val size: Long,
        val notes: String,
        val fileName: String,
        /** "sha256:…" of the APK as GitHub reports it (empty on old releases). */
        val digest: String = "",
        val delta: DeltaPatch? = null
    )

    data class DeltaPatch(
        val url: String,
        val size: Long,
        val digest: String,
        val baseDigest: String
    )

    sealed class Check {
        class Available(val update: Update) : Check()
        object UpToDate : Check()
        /** No stable release published yet. */
        object NoRelease : Check()
        class Failed(val reason: String) : Check()
    }

    val flavor: String get() = BuildConfig.FLAVOR

    /** Test builds when chosen in Settings → Update; until a choice is made, whatever is installed
     *  (someone on a test build hears about the next test build, not about the older release). */
    fun devChannel(context: Context): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        return if (prefs.contains(PREF_DEV)) prefs.getBoolean(PREF_DEV, false)
               else installedVersion(context).contains("dev", ignoreCase = true)
    }

    // The first reader may be a lazy settings item inside an existing Compose snapshot.
    // Keep process-wide state independent of that snapshot and collect it in each UI.
    internal data class UpdateState(val channelRevision: Long = 0, val transfer: Transfer? = null)
    private val mutableState = MutableStateFlow(UpdateState())
    internal val state = mutableState.asStateFlow()
    internal val transfer: Transfer? get() = state.value.transfer

    @androidx.annotation.MainThread
    fun setDevChannel(context: Context, on: Boolean) {
        if (transfer is Transfer.Downloading) return
        val changed = devChannel(context) != on
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_DEV, on).apply()
        if (changed) mutableState.value = UpdateState(state.value.channelRevision + 1)
    }

    fun installedVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()

    @Suppress("DEPRECATION")
    fun installedBuild(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }.getOrDefault(0L)

    /** Blocking (network): call off the main thread. */
    fun check(context: Context, dev: Boolean): Check = runCatching {
        if (dev) checkDev(context) else checkStable(context)
    }.getOrElse { Check.Failed(it.message ?: it.javaClass.simpleName) }

    private fun get(url: String): Pair<Int, String> {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15000; conn.readTimeout = 20000
        return try {
            val code = conn.responseCode
            code to (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally { conn.disconnect() }
    }

    private fun checkStable(context: Context): Check {
        val (code, body) = get("https://api.github.com/repos/$REPO/releases/latest")
        if (code == 404) return Check.NoRelease
        if (code !in 200..299) return Check.Failed("HTTP $code")
        val release = JSONObject(body)
        val tag = release.optString("tag_name")
        val asset = assets(release).firstOrNull { it.optString("name").endsWith("-$flavor.apk") }
            ?: return Check.Failed("no $flavor APK in $tag")
        if (!Version.parse(tag).newerThan(Version.parse(installedVersion(context)))) return Check.UpToDate
        return Check.Available(update(asset, tag, release.optString("body"), assets(release), context))
    }

    private fun checkDev(context: Context): Check {
        val (code, body) = get("https://api.github.com/repos/$DEV_REPO/releases/tags/dev")
        if (code !in 200..299) return Check.Failed("HTTP $code")
        val release = JSONObject(body)
        // YurNLator-dev-230-abc1234.apk (standard) / YurNLator-dev-230-abc1234-ludashi2.apk
        val re = if (flavor == "standard") Regex("""YurNLator-dev-(\d+)-[0-9a-f]+\.apk""")
                 else Regex("""YurNLator-dev-(\d+)-[0-9a-f]+-${Regex.escape(flavor)}\.apk""")
        val best = assets(release).mapNotNull { a -> re.matchEntire(a.optString("name"))?.let { it.groupValues[1].toLong() to a } }
            .maxByOrNull { it.first } ?: return Check.Failed(
                if (flavor != "standard" && flavor != "ludashi2") "test builds: standard and Ludashi 2 only" else "no $flavor APK")
        // A build's versionCode is its CI run number, the number in the APK name.
        if (best.first <= installedBuild(context)) return Check.UpToDate
        return Check.Available(update(best.second, "dev ${best.first}", release.optString("body"), assets(release), context))
    }

    private fun assets(release: JSONObject): List<JSONObject> {
        val arr = release.optJSONArray("assets") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun update(asset: JSONObject, version: String, notes: String, assets: List<JSONObject>, context: Context): Update {
        val fullName = asset.optString("name")
        val fullDigest = asset.optString("digest")
        val fullSize = asset.optLong("size")
        val metadataAsset = assets.firstOrNull { it.optString("name") == "$fullName.patch.json" }
        val patchAsset = assets.firstOrNull { it.optString("name") == "$fullName.patch" }
        val delta = if (metadataAsset != null && patchAsset != null && fullDigest.startsWith("sha256:") &&
            patchAsset.optLong("size") > 0 && patchAsset.optLong("size") * 10 < fullSize * 9) {
            runCatching {
                val (code, raw) = get(metadataAsset.getString("browser_download_url"))
                if (code !in 200..299) return@runCatching null
                val metadata = JSONObject(raw)
                val baseDigest = metadata.getString("base_sha256")
                val targetDigest = metadata.getString("target_sha256")
                val patchDigest = metadata.getString("patch_sha256")
                if (metadata.optString("variant") != flavor ||
                    !targetDigest.equals(fullDigest.substringAfter(':'), true) ||
                    !patchDigest.equals(patchAsset.optString("digest").substringAfter(':'), true)) return@runCatching null
                DeltaPatch(patchAsset.getString("browser_download_url"), patchAsset.getLong("size"),
                    patchAsset.optString("digest"), baseDigest)
            }.getOrNull()
        } else null
        return Update(version, asset.optString("browser_download_url"), fullSize, notes.trim(), fullName, fullDigest, delta)
    }

    private fun dir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    // The banner and the settings sheet can be visible at the same time.
    sealed class Transfer(val update: Update) {
        class Downloading(update: Update) : Transfer(update)
        class Ready(update: Update, val apk: File) : Transfer(update) {
            internal var installPending = true
        }
        class Failed(update: Update) : Transfer(update)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @androidx.annotation.MainThread
    fun clearResult() {
        if (transfer !is Transfer.Downloading) mutableState.value = state.value.copy(transfer = null)
    }

    /** Only the file work runs off the main thread. Closing either UI leaves it running. */
    @androidx.annotation.MainThread
    fun startDownload(context: Context, update: Update) {
        val current = transfer
        if (current is Transfer.Downloading || current is Transfer.Ready && current.update.url == update.url) return
        val app = context.applicationContext
        mutableState.value = state.value.copy(transfer = Transfer.Downloading(update))
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                try {
                    download(app, update)
                } catch (e: Exception) {
                    android.util.Log.w("AppUpdater", "Update download failed", e)
                    null
                }
            }
            val result = if (apk != null) Transfer.Ready(update, apk) else Transfer.Failed(update)
            mutableState.value = state.value.copy(transfer = result)
        }
    }

    @androidx.annotation.MainThread
    fun installOnce(context: Context, ready: Transfer.Ready) {
        if (transfer !== ready || !ready.installPending) return
        ready.installPending = false
        if (canInstall(context)) install(context, ready.apk)
    }

    /** The downloaded, checked APK, or null on failure / cancel. Blocking. */
    private fun download(context: Context, update: Update): File? {
        val file = File(dir(context), update.fileName)
        DownloadTracker.begin(DOWNLOAD_KEY)
        return try {
            update.delta?.takeIf {
                val installed = File(context.applicationInfo.sourceDir)
                installed.isFile && sha256(installed).equals(it.baseDigest, true)
            }?.let { delta ->
                val patch = File(dir(context), "${update.fileName}.patch")
                val reconstructed = File(dir(context), "${update.fileName}.rebuilt.apk")
                dir(context).listFiles()?.filter { it != patch && it != reconstructed }?.forEach { it.delete() }
                if (patch.length() > delta.size) patch.delete()
                val downloaded = DownloadTracker.download(DOWNLOAD_KEY, delta.url, patch, true, expectedSize = delta.size)
                if (downloaded && patch.length() == delta.size && digestMatches(patch, delta.digest)) {
                    reconstructed.delete()
                    DownloadTracker.installing(DOWNLOAD_KEY)
                    val result = com.cundong.utils.PatchUtils.patch(
                        context.applicationInfo.sourceDir, reconstructed.absolutePath, patch.absolutePath
                    )
                    if (result == com.cundong.utils.PatchUtils.SUCCESS &&
                        (update.size <= 0 || reconstructed.length() == update.size) && digestMatches(reconstructed, update.digest)) {
                        patch.delete()
                        return reconstructed
                    }
                    reconstructed.delete()
                }
                patch.delete()
            }
            dir(context).listFiles()?.filter { it.name != file.name }?.forEach { it.delete() }
            // A partial file longer than the APK is broken: start that one over.
            if (update.size > 0 && file.length() > update.size) file.delete()
            val ok = DownloadTracker.download(DOWNLOAD_KEY, update.url, file, true, expectedSize = update.size)
            if (ok && (update.size <= 0 || file.length() == update.size) && digestMatches(file, update.digest)) file
            else { file.delete(); null }
        } catch (e: DownloadTracker.CancelledException) {
            file.delete(); null
        } finally {
            DownloadTracker.finish(DOWNLOAD_KEY)
        }
    }

    private fun digestMatches(file: File, digest: String): Boolean {
        if (!digest.startsWith("sha256:", ignoreCase = true)) return true
        DownloadTracker.installing(DOWNLOAD_KEY)
        val hex = sha256(file)
        return hex.equals(digest.substringAfter(':'), ignoreCase = true)
    }

    private fun sha256(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Android 8+: the user allows this app to install apps once. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Opens Android's installer for [apk] (it updates the app in place: same package and signature). */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".tileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** "v0.2.0", "0.1.0-dev.217": numbers, then a dev build number (a dev build is older than its release). */
    data class Version(val nums: List<Int>, val dev: Int?) {
        fun newerThan(o: Version): Boolean {
            for (i in 0 until maxOf(nums.size, o.nums.size)) {
                val a = nums.getOrElse(i) { 0 }; val b = o.nums.getOrElse(i) { 0 }
                if (a != b) return a > b
            }
            // Test builds are numbered after the release they follow (1.1.3 is out, then
            // 1.1.3-dev.N), so a test build is newer than the release with the same number:
            // someone on 1.1.3-dev.344 is not offered 1.1.3.
            return when {
                dev != null && o.dev == null -> true
                dev != null && o.dev != null -> dev > o.dev
                else -> false
            }
        }

        companion object {
            fun parse(v: String): Version {
                val s = v.trim().removePrefix("v").removePrefix("V")
                val main = s.substringBefore('-')
                val nums = main.split('.').mapNotNull { it.toIntOrNull() }
                val dev = Regex("""dev\.?(\d+)""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                return Version(nums, dev)
            }
        }
    }
}
