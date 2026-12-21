package com.winlator.cmod.ydc

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.winlator.cmod.widget.LogView
import com.winlator.cmod.bench.Bench
import com.winlator.cmod.bench.Combo
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Owned by the watchdog. A step may start only after its report has reached disk. */
class YdcCheckpoint private constructor(
    private val context: Context, private val folder: File, private val combo: Combo
) {
    private val memory = ActivityManager.MemoryInfo()
    private val manager = context.getSystemService(ActivityManager::class.java)!!
    private val samples = StringBuilder()
    private var acknowledged = 0
    private var savedAt = -1000L

    fun sample(row: JSONObject) {
        if (!row.optBoolean("ydc") || row.optInt("mode", -1) != combo.workload.id) return
        manager.getMemoryInfo(memory)
        val available = memory.availMem / YdcWorkload.MIB
        val swap = runCatching {
            File("/proc/meminfo").useLines { swapUsage(it) }
        }.getOrNull() ?: "—"
        row.put("availableMiB", available).put("swap", swap)
        val now = SystemClock.elapsedRealtime()
        val serial = row.optInt("request")
        val next = serial > acknowledged
        if (!next && now - savedAt < 1000) return
        val phase = row.optString("phase")
        val growth = (combo.workload.pressure && phase == "pressure") ||
            (combo.workload.streamed && phase in setOf("texture-memory", "mixed-buffer", "streaming", "mixed"))
        val allow = !growth || YdcWorkload.allowGrowth(memory.availMem, memory.totalMem, memory.threshold, memory.lowMemory)
        val passes = row.optLong("passes")
        val step = row.optLong("step")
        val progress = if (combo.workload.pressure)
            "confirmed=${passes * 128} MiB · target=$step MiB" else "step=$step · passes=$passes"
        if (combo.workload.streamed || combo.workload == YdcWorkload.GRAPHICS_PRESSURE)
            samples.appendLine("uploads=${row.optLong("uploads")} · revisits=${row.optLong("revisits")} · frames=${row.optLong("framesChecked")}")
        samples.appendLine("${row.optLong("elapsedMs")} ms · $phase · $progress · verified=${row.optLong("verified")} · " +
            "peak=${row.optLong("peak") / 1024} KiB · RAM available=$available/${memory.totalMem / YdcWorkload.MIB} MiB · " +
            "swap used=$swap · mask=${row.optInt("tested")}" +
            if (next && !allow) " · STOP" else "")
        if (next && phase == "texture-complete")
            YdcWorkload.formatLine(row, step.toInt())?.let { samples.appendLine(it) }
        synchronized(Bench) {
            // Cancellation and finalization must win over a late watchdog write.
            val state = Bench.load(context) ?: return
            if (!state.awaiting || state.combos.getOrNull(state.next)?.reportId != combo.reportId) return
            val text = "${combo.label}\nYDC · checkpoint\n$samples"
            write(report(context, combo.reportId), text)
            if (next) export(context, combo.reportId, text)
            savedAt = now
            if (next) {
                write(File(folder, "ydc-permit.txt"), "$serial ${if (allow) 1 else 0}\n")
                acknowledged = serial
            }
        }
    }

    companion object {
        // The private report remains authoritative when shared storage is unavailable.
        fun export(context: Context, id: Long, text: String) {
            runCatching {
                write(File(LogView.getLogsDirectory(context), "ydc-report-$id.txt"), text)
            }.onFailure { Log.w("YDC", "Cannot export report $id", it) }
        }

        private fun write(file: File, text: String) {
            // A failed rename must throw: never acknowledge a step whose report was not committed.
            val parent = file.parentFile!!
            Files.createDirectories(parent.toPath())
            val temp = File.createTempFile("ydc-", ".tmp", parent)
            try {
                temp.outputStream().use { stream ->
                    stream.write(text.toByteArray())
                    stream.fd.sync()
                }
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }

        internal fun swapUsage(lines: Sequence<String>): String? {
            var total = -1L
            var free = -1L
            for (line in lines) {
                val key = line.substringBefore(':')
                if (key != "SwapTotal" && key != "SwapFree") continue
                val kb = line.substringAfter(':').substringBefore("kB").trim().toLongOrNull() ?: return null
                if (key == "SwapTotal") total = kb else free = kb
                if (free in 0..total) return "${(total - free) / 1024}/${total / 1024} MiB"
            }
            return null
        }

        fun report(context: Context, id: Long) = File(context.filesDir, "ydc/reports/YDC-$id.txt")

        @JvmStatic fun open(context: Context, folder: File): YdcCheckpoint? {
            val state = Bench.load(context) ?: return null
            val combo = state.combos.getOrNull(state.next) ?: return null
            if (!state.awaiting || !combo.vulkan || combo.reportId <= 0) return null
            return YdcCheckpoint(context, folder, combo)
        }
    }
}
