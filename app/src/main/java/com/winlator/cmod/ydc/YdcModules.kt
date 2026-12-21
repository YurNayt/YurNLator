package com.winlator.cmod.ydc

import android.app.Application
import android.net.Uri
import com.winlator.cmod.R
import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.ui.uiStr
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.TimeUnit

data class YdcPack(val id: String, val title: String, val version: Int, val installed: Int,
                   val size: Long, val sha: String) {
    companion object {
        fun parse(json: String): List<YdcPack> {
            val rows = JSONArray(json)
            return List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                YdcPack(row.getString("id"), row.getString("title"), row.getInt("version"),
                    row.getInt("installed"), row.getLong("size"), row.getString("sha256"))
            }
        }
    }
}

internal object YdcModules {
    private const val BASE = "https://raw.githubusercontent.com/YurNayt/YurNLator/main/"
    const val TRACK = "ydc:module"
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).followRedirects(false).build()
    }

    private fun limited(input: InputStream, limit: Long): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return bytes.toByteArray()
            if (bytes.size() + count > limit) throw IOException(uiStr(R.string.ydc_invalid))
            bytes.write(buffer, 0, count)
        }
    }

    fun catalog(): String {
        val request = Request.Builder().url(BASE + "app/src/main/python/ydc_catalog.json").build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException(uiStr(R.string.ydc_invalid))
            limited(body.byteStream(), 65536).toString(Charsets.UTF_8)
        }
    }

    fun stage(app: Application, root: File, pack: YdcPack, uri: Uri?): File {
        if (root.usableSpace < pack.size) throw IOException(uiStr(R.string.ydc_space))
        if (uri != null) {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException(uiStr(R.string.ydc_invalid))
            val data = input.use { limited(it, pack.size) }
            return File.createTempFile("import-", ".part", root).apply { writeBytes(data) }
        }
        val part = File(root, pack.sha + ".part")
        if (Files.isSymbolicLink(part.toPath())) throw IOException(uiStr(R.string.ydc_invalid))
        val url = BASE + "ydc/modules/${pack.id}-${pack.version}.zip"
        val ok = DownloadTracker.download(TRACK, url, part, resumeExisting = true,
            expectedSize = pack.size, maxBytes = pack.size)
        if (!ok) throw IOException(uiStr(R.string.ydc_download_failed))
        if (DownloadTracker.isCancelled(TRACK)) throw DownloadTracker.CancelledException()
        DownloadTracker.installing(TRACK)
        return part
    }
}
