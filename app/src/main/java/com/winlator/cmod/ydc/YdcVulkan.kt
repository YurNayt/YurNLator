package com.winlator.cmod.ydc

import android.content.Context
import com.winlator.cmod.R
import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.ui.uiStr
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only this APK-pinned Wine executable is allowed. The data catalog cannot select code. */
internal object YdcVulkan {
    const val TITLE = "YDC Vulkan"
    const val EXE = "ydc-vulkan.exe"
    private const val URL = "https://raw.githubusercontent.com/YurNayt/YurNLator/main/ydc/modules/vulkan-1.exe"
    private const val SHA = "342b0be5279d7b249f12b4ae5dd38862403f5f9d6f4e863901658f88e2fe9f8c"
    private const val SIZE = 15872L
    private fun file(context: Context) = File(context.filesDir, "ydc/modules/$EXE")

    private fun verified(file: File): ByteArray {
        if (Files.isSymbolicLink(file.toPath()) || file.length() != SIZE)
            throw IOException(uiStr(R.string.ydc_invalid))
        val bytes = file.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (digest != SHA) throw IOException(uiStr(R.string.ydc_invalid))
        return bytes
    }

    fun installed(context: Context) = runCatching { verified(file(context)) }.isSuccess

    fun download(context: Context) {
        val target = file(context)
        val root = target.parentFile!!
        if (!root.isDirectory && !root.mkdirs()) throw IOException(root.path)
        val temp = File.createTempFile("vulkan-", ".part", root)
        try {
            if (!DownloadTracker.download(YdcModules.TRACK, URL, temp, expectedSize = SIZE, maxBytes = SIZE))
                throw IOException(uiStr(R.string.ydc_download_failed))
            DownloadTracker.installing(YdcModules.TRACK)
            verified(temp)
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    fun remove(context: Context) { Files.deleteIfExists(file(context).toPath()) }

    fun prepare(context: Context, folder: File) {
        val bytes = verified(file(context))
        val temp = File.createTempFile("ydc-", ".tmp", folder)
        try {
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), File(folder, EXE).toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    fun passed(r: JSONObject) = r.optInt("ydc") == 1 && r.optBoolean("done") &&
        r.optString("stage") == "done" && r.optString("error").isBlank() && r.optInt("code", -1) == 0 &&
        r.optLong("bytes") >= 8388608 && r.optLong("elapsedMs") >= 30000 &&
        r.optInt("passes") >= 3 && r.optInt("verified") >= 3 && r.optLong("mismatch") == 4294967295L

    fun describe(r: JSONObject, fallback: String): String = buildString {
        if (r.optInt("ydc") != 1) {
            append(fallback.ifBlank { uiStr(R.string.ydc_no_result) })
            return@buildString
        }
        appendLine("${r.optString("adapter")} · Vulkan ${r.optString("api")} · driver ${r.optLong("driver")}")
        if (!passed(r)) {
            appendLine("${r.optString("stage")} · ${r.optString("error").ifBlank { uiStr(R.string.ydc_no_result) }} · VkResult ${r.optInt("code")}")
            val word = r.optLong("mismatch", -1)
            if (word in 0L..2097151L) appendLine("Buffer offset: ${word * 4}")
        }
        appendLine("VK_KHR_swapchain ${r.optInt("swapchain")} · VK_EXT_memory_budget ${r.optInt("budget")}")
        appendLine(uiStr(R.string.ydc_caps, r.optInt("extensions"), r.optString("bc")))
        append(uiStr(R.string.ydc_stats, r.optLong("elapsedMs"), r.optInt("passes"),
            r.optInt("verified"), r.optLong("bytes") / 1024))
    }
}
