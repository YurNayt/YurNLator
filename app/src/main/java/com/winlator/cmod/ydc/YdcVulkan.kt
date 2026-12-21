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
    private const val URL = "https://raw.githubusercontent.com/YurNayt/YurNLator/main/ydc/modules/vulkan-2.exe"
    private const val SHA = "88ea52acf33be7e18aa42dac297b3981854c306c1e020ab13b6b531e4e0df8c1"
    private const val SIZE = 33792L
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

    fun prepare(context: Context, folder: File, workload: YdcWorkload) {
        for (name in listOf("ydc-mode.txt", "ydc-permit.txt", "ydc-permit.txt.new", "ydc-permit.txt.bak"))
            Files.deleteIfExists(File(folder, name).toPath())
        Files.write(File(folder, "ydc-mode.txt").toPath(), workload.id.toString().toByteArray(),
            java.nio.file.StandardOpenOption.CREATE_NEW)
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

    fun passed(r: JSONObject) = YdcWorkload.from(r.optInt("mode")).accepts(r)

    fun describe(r: JSONObject, fallback: String): String = buildString {
        if (r.optInt("ydc") != 1) {
            append(fallback.ifBlank { uiStr(R.string.ydc_no_result) })
            return@buildString
        }
        appendLine("${r.optString("adapter")} · Vulkan ${r.optString("api")} · driver ${r.optLong("driver")}")
        val workload = YdcWorkload.from(r.optInt("mode"))
        if (workload == YdcWorkload.TEXTURE) {
            val mask = r.optInt("tested")
            appendLine("BC · " + (1..7).joinToString(" ") { if (mask and (1 shl (it - 1)) != 0) "$it✓" else "$it–" })
        }
        if (!r.optBoolean("done")) {
            appendLine("${r.optString("stage")} · ${r.optString("error").ifBlank { uiStr(R.string.ydc_no_result) }} · VkResult ${r.optInt("code")}")
            val word = r.optLong("mismatch", -1)
            if (word in 0L..4294967294L) appendLine("Buffer offset: ${word * 4}")
        }
        appendLine("VK_KHR_swapchain ${r.optInt("swapchain")} · VK_EXT_memory_budget ${r.optInt("budget")}")
        appendLine(uiStr(R.string.ydc_caps, r.optInt("extensions"), r.optString("bc")))
        if (workload == YdcWorkload.PRESSURE)
            appendLine(uiStr(R.string.ydc_confirmed, 128 * r.optInt("verified"), r.optInt("step")))
        if (workload != YdcWorkload.COMPUTE)
            append(uiStr(R.string.ydc_stress_stats, r.optLong("elapsedMs"), r.optLong("passes"),
                r.optLong("verified"), r.optLong("peak") / 1024))
        else append(uiStr(R.string.ydc_stats, r.optLong("elapsedMs"), r.optInt("passes"),
            r.optInt("verified"), r.optLong("bytes") / 1024))
    }
}
