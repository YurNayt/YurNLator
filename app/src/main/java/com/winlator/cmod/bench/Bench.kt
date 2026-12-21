package com.winlator.cmod.bench

import com.winlator.cmod.ydc.YdcVulkan
import com.winlator.cmod.ydc.YdcWorkload
import com.winlator.cmod.ydc.YdcCheckpoint
import android.app.Activity
import android.content.Context
import android.content.Intent
import com.winlator.cmod.session.SessionLogs
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.AtomicFile
import android.util.Log
import android.widget.Toast
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.session.GpuDeviceError
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private fun benchmarkDeviceLabel(): String {
    val parts = linkedSetOf(Build.MANUFACTURER, Build.MODEL)
    val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else Build.HARDWARE.orEmpty()
    if (soc.isNotBlank()) parts += soc
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Bundle finder, stage 1 (hidden developer option): runs YurNBench in one container with every
 * chosen combination of GPU driver, DXVK and FEXCore / Box64, and keeps the results.
 *
 * Wine / Proton stays the container's for the whole series: changing it means another runtime and
 * prefix, so it's chosen once by picking the container.
 *
 * One run = a temporary shortcut (files/bench/run.desktop) whose settings override the container's
 * (driver, DXVK, emulator), pointing at YurNBench in the container's drive C:. The game screen in
 * bench mode watches YurNBench's heartbeat and result files and closes the session itself
 * ([Watchdog]); back on the bundle finder tab, [onReturn] reads the outcome and starts the next run.
 * The whole series lives in files/bench/state.json, so it survives the app being closed between runs.
 */
data class Combo(
    val driverId: String,
    val driverLabel: String,
    /** For DX12 runs: the container's DXVK (its dxgi.dll presents for VKD3D); not compared. */
    val dxvk: String,
    /** "FEXCore" or "Box64" (WOWBox64 on arm64ec is stored as Box64, like the editors do). */
    val emulator: String,
    val emulatorVersion: String,
    /** "d3d11" (DXVK), "d3d12" (VKD3D) or a direct YDC Vulkan probe. */
    val api: String = API11,
    val vkd3d: String = "",
    /** Vulkan wrapper id ("" = the container's) and its name for the label. */
    val wrapper: String = "",
    val wrapperLabel: String = "",
    /**
     * Clock limits of the run ([com.winlator.cmod.perf.FreqTuner.Profile.encode]); "" = not part of a
     * clock search (the game keeps its own), [FREQ_SYSTEM] = no limits.
     */
    val freq: String = "",
    val freqLabel: String = "",
    val sceneRepeats: Int = 0,
    val fexPreset: String = "",
    val boxPreset: String = "",
    val presetLabel: String = "",
    val sceneVersion: Int = 0,
    val crossPreset: String = "",
    val advanced: Map<String, String> = emptyMap(),
    val workload: YdcWorkload = YdcWorkload.COMPUTE,
    val reportId: Long = 0,
    val vkOption: Int = 0,
) {
    val optionKey by lazy { BenchOptions.fingerprint(advanced) }
    val vulkan: Boolean get() = api == VULKAN
    val dx12: Boolean get() = api == API12
    /** DXVK for DX11 runs, VKD3D for DX12 runs: the translation layer the run compares. */
    val layer: String get() = if (vulkan) "${YdcVulkan.TITLE} · ${workload.title}${workload.suffix(vkOption)}" else if (dx12) "VKD3D $vkd3d" else "DXVK $dxvk"
    val label: String get() = "$driverLabel · " + (if (wrapperLabel.isNotEmpty()) "$wrapperLabel · " else "") +
        "$layer · ${translatorLabel(emulator, emulatorVersion)}" +
        (if (freqLabel.isNotEmpty()) " · $freqLabel" else "") +
        (if (advanced.isNotEmpty()) " · " + (advanced["screenSize"] ?: "1920x1080") + " #" + optionKey.take(6) else "") +
        (if (presetLabel.isNotEmpty()) " · $presetLabel" else "") +
        (if (sceneVersion > 0) " · YurNBench v$sceneVersion" else if (sceneRepeats > 0) " · ×$sceneRepeats" else "")
    /** Same bundle (for averaging repeated runs). */
    val key: String get() = listOf(if (vulkan) "$api-${workload.id}-$vkOption" else api, driverId, if (dx12) vkd3d else dxvk, emulator, emulatorVersion).joinToString("|") +
        (if (wrapper.isNotEmpty()) "|w=$wrapper" else "") + (if (freq.isNotEmpty()) "|f=$freq" else "") +
        (if (sceneVersion > 0) "|scene=$sceneVersion" else if (sceneRepeats > 0) "|reps=$sceneRepeats" else "") +
        (if (fexPreset.isNotEmpty()) "|fex=$fexPreset" else "") +
        (if (crossPreset.isNotEmpty()) "|cross=$crossPreset" else "") +
        (if (boxPreset.isNotEmpty()) "|box=$boxPreset" else "") +
        (if (optionKey.isNotEmpty()) "|options=$optionKey" else "")

    fun toJson(): JSONObject = JSONObject().put("advanced", JSONObject(advanced)).put("driver", driverId).put("driverLabel", driverLabel).put("dxvk", dxvk)
        .put("emulator", emulator).put("emulatorVersion", emulatorVersion).put("api", api).put("vkd3d", vkd3d)
        .put("workload", workload.id).put("vkOption", vkOption).put("reportId", reportId)
        .put("wrapper", wrapper).put("wrapperLabel", wrapperLabel).put("freq", freq).put("freqLabel", freqLabel)
        .put("sceneRepeats", sceneRepeats).put("crossPreset", crossPreset).put("fexPreset", fexPreset).put("boxPreset", boxPreset).put("presetLabel", presetLabel).put("sceneVersion", sceneVersion)

    companion object {
        const val SCENE_VERSION = 10
        const val VULKAN = "ydc-vulkan"
        const val API11 = "d3d11"
        const val API12 = "d3d12"
        const val FREQ_SYSTEM = "-"
        fun from(o: JSONObject) = Combo(o.optString("driver"), o.optString("driverLabel"), o.optString("dxvk"),
            o.optString("emulator"), o.optString("emulatorVersion"), o.optString("api").ifEmpty { API11 }, o.optString("vkd3d"),
            o.optString("wrapper"), o.optString("wrapperLabel"), o.optString("freq"), o.optString("freqLabel"),
            o.optInt("sceneRepeats").takeIf { it in 1..24 } ?: 0, o.optString("fexPreset"),
            o.optString("boxPreset"), o.optString("presetLabel"), o.optInt("sceneVersion"), o.optString("crossPreset"),
            BenchOptions.read(o.optJSONObject("advanced")), YdcWorkload.from(o.optInt("workload")), o.optLong("reportId"), o.optInt("vkOption"))
    }
}

data class Phase(
    val avg: Double,
    val low1: Double,
    val frames: Int,
    val gpuMs: Double = 0.0,
    val gpuLow1: Double = 0.0,
    val gpuSamples: Int = -1,
) {
    val gpuFps: Double get() = if (gpuMs.isFinite() && gpuMs > 0.05) 1000.0 / gpuMs else 0.0
    val hasValidTiming: Boolean get() = frames > 0 && gpuSamples > 0 && gpuMs.isFinite() && gpuMs > 0

    fun toJson(): JSONObject = JSONObject().put("avg", avg).put("low1", low1).put("frames", frames)
        .put("gpu_ms", gpuMs).put("gpu_low1", gpuLow1).put("gpu_samples", gpuSamples)

    companion object {
        fun from(o: JSONObject?) = Phase(o?.optDouble("avg", 0.0) ?: 0.0, o?.optDouble("low1", 0.0) ?: 0.0,
            o?.optInt("frames") ?: 0, o?.optDouble("gpu_ms", 0.0) ?: 0.0, o?.optDouble("gpu_low1", 0.0) ?: 0.0,
            o?.optInt("gpu_samples", -1) ?: -1)
    }
}

data class RunResult(
    val combo: Combo,
    /** ok | failed | crash | timeout | skipped | gpu_device_error | interrupted */
    val status: String,
    val detail: String,
    val adapter: String,
    val cpuSt: Double,
    val cpuMt: Double,
    val gpu: Phase,
    val mix: Phase,
    val seconds: Double,
    val tempBefore: Float,
    val tempAfter: Float,
    /** The watchdog's per-phase clocks, cycles, GPU load and temperature ([Telemetry]); may be empty. */
    val telemetry: JSONObject = JSONObject(),
    /** The YurNBench phase the run ended in (for a crash: where it happened). */
    val phase: String = "",
    /** Device identity is stored with the result so scores remain interpretable when compared later. */
    val device: String = benchmarkDeviceLabel(),
    /** Guest resolution used for this run; empty on older saved results. */
    val resolution: String = combo.advanced["screenSize"] ?: "1920x1080",
) {
    val ok: Boolean get() = status == "ok"

    private fun ph(name: String): JSONObject? = telemetry.optJSONObject("phases")?.optJSONObject(name)

    /** Clock / maximum during a phase (1.0 = full clocks, lower = throttled); null when unknown. */
    private fun ratio(name: String, key: String): Double? = ph(name)?.optDouble(key, -1.0)?.takeIf { it > 0.05 }

    val cpuStRatio: Double? get() = ratio("cpu-single", "cpu_top_ratio") ?: ratio("cpu", "cpu_top_ratio")
    val cpuMtRatio: Double? get() = ratio("cpu", "cpu_ratio")
    val gpuRatio: Double? get() = ratio("gpu", "gpu_ratio")
    val mixGpuRatio: Double? get() = ratio("mix", "gpu_ratio")
    val mixCpuRatio: Double? get() = ratio("mix", "cpu_top_ratio")
    fun gpuMhz(name: String): Double = ph(name)?.optDouble("gpu_mhz", -1.0) ?: -1.0
    fun cpuMhz(name: String): Double = ph(name)?.optDouble("cpu_mhz", -1.0) ?: -1.0
    fun gpuBusy(name: String): Double = ph(name)?.optDouble("gpu_busy", -1.0) ?: -1.0
    /** The CPU clock by cycles (root): hardware cycles / busy core time, MHz; -1 when not measured. */
    fun hwMhz(name: String): Double = ph(name)?.optDouble("hw_mhz", -1.0) ?: -1.0
    val maxCpuTemp: Int get() = listOf("cpu", "gpu", "mix").maxOf { ph(it)?.optInt("cpu_temp", -1) ?: -1 }

    /**
     * CPU work per cycle in the CPU phase: how well the emulator turns cycles into work.
     * Cycles from the hardware counters (root), else the game's CPU time × clock, else all cores' clocks.
     */
    val cpuPerMcycle: Double get() = cpuCycles.takeIf { it > 0 }?.let { cyc -> (cpuSt * 2 + cpuMt * 4) / cyc } ?: 0.0

    /** Megacycles spent in the CPU phase and where the number comes from: "hw", "busy" or "clocks". */
    val cpuCycles: Double get() = ph("cpu")?.let { p ->
        p.optDouble("hw_mcycles", 0.0).takeIf { it > 0 } ?: p.optDouble("busy_mcycles", 0.0).takeIf { it > 0 }
            ?: p.optDouble("cpu_mcycles", 0.0)
    } ?: 0.0
    val cyclesSource: String get() = ph("cpu")?.let { p ->
        when { p.optDouble("hw_mcycles", 0.0) > 0 -> "hw"; p.optDouble("busy_mcycles", 0.0) > 0 -> "busy"; else -> "clocks" }
    } ?: ""
    fun cpuLoad(name: String): Double = ph(name)?.optDouble("cpu_load", -1.0) ?: -1.0
    fun procCpu(name: String): Double = ph(name)?.optDouble("proc_cpu_s", 0.0) ?: 0.0
    fun ipc(name: String): Double = ph(name)?.optDouble("ipc", 0.0) ?: 0.0
    val rootUsed: Boolean get() = telemetry.optJSONObject("root")?.optBoolean("enabled") == true
    val rootNote: String get() = telemetry.optJSONObject("root")?.let { r ->
        listOfNotNull(r.optString("sources").takeIf { it.isNotBlank() }, r.optString("perf_error").takeIf { it.isNotBlank() }).joinToString(" · ")
    }.orEmpty()
    val gpuReps: Int get() = telemetry.optInt("gpu_reps", 0)

    /**
     * One number to sort by: frame rates weigh most (GPU and CPU+GPU, their 1% lows half as
     * much), the multi-core CPU score adds a little. Same formula for every run, so only the
     * order matters.
     */
    // DX11 uses one display scale across devices for the new synthetic benchmark.
    private val scoreScale: Double get() = if (combo.sceneVersion >= 10 && combo.api == Combo.API11) 2.2 else 1.0

    val score: Int get() = if (!ok) 0 else scoreOf(gpuPower, mix.avg, gpuLowPower, mix.low1, cpuMt)

    val gpuLowPower: Double get() = gpu.gpuLow1
    val gpuPower: Double get() = gpu.gpuFps

    /**
     * The same score as if the phone had kept its full clocks: each part divided by how far its
     * clock was held down (never more than ×2). An estimate: speed doesn't follow the clock exactly.
     */
    val scoreFullClocks: Int get() {
        if (!ok) return 0
        fun up(v: Double, r: Double?) = if (r == null) v else v / r.coerceIn(0.5, 1.0)
        val mixR = listOfNotNull(mixGpuRatio, mixCpuRatio).minOrNull()
        return scoreOf(up(gpuPower, gpuRatio), up(mix.avg, mixR), up(gpuLowPower, gpuRatio), up(mix.low1, mixR), up(cpuMt, cpuMtRatio))
    }

    /** How much was lost to throttling, in percent (0 when the clocks stayed up or are unreadable). */
    val throttlePercent: Int get() = if (score <= 0) 0 else ((scoreFullClocks - score) * 100 / score).coerceAtLeast(0)

    fun toJson(): JSONObject = JSONObject().put("combo", combo.toJson()).put("status", status).put("detail", detail)
        .put("adapter", adapter).put("cpuSt", cpuSt).put("cpuMt", cpuMt)
        .put("gpu", gpu.toJson()).put("mix", mix.toJson())
        .put("seconds", seconds).put("tempBefore", tempBefore.toDouble()).put("tempAfter", tempAfter.toDouble())
        .put("device", device).put("resolution", resolution)
        .put("telemetry", telemetry).put("phase", phase)

    private fun scoreOf(gpuAvg: Double, mixAvg: Double, gpuLow: Double, mixLow: Double, cpuMt: Double) =
        ((4 * gpuAvg + 4 * mixAvg + 2 * (gpuLow + mixLow) + cpuMt / 50.0) * scoreScale).toInt()

    companion object {
        fun from(o: JSONObject) = RunResult(
            Combo.from(o.optJSONObject("combo") ?: JSONObject()), o.optString("status"), o.optString("detail"),
            o.optString("adapter"), o.optDouble("cpuSt", 0.0), o.optDouble("cpuMt", 0.0),
            Phase.from(o.optJSONObject("gpu")), Phase.from(o.optJSONObject("mix")), o.optDouble("seconds", 0.0),
            o.optDouble("tempBefore", 0.0).toFloat(), o.optDouble("tempAfter", 0.0).toFloat(),
            o.optJSONObject("telemetry") ?: JSONObject(), o.optString("phase"), o.optString("device"), o.optString("resolution"),
        ).let { run ->
            if (run.ok && !run.combo.vulkan && run.phase != "game" && !run.telemetry.optBoolean("game") &&
                (run.gpu.gpuFps <= 0 || run.gpu.gpuLow1 <= 0 || run.mix.gpuMs <= 0))
                run.copy(status = "failed", detail = "No valid GPU timing in saved result")
            else run
        }
    }
}

/**
 * A game as the benchmark (instead of YurNBench): its shortcut, extra launch arguments (its
 * built-in benchmark, e.g. "-benchmark"), seconds of warm-up after it starts rendering and of
 * measuring. Our HUD's counter measures it, so any game works.
 */
data class BenchGame(
    val shortcutPath: String,
    val name: String,
    val args: String,
    val warmup: Int,
    val measure: Int,
    /** "game" uses an existing shortcut; other benchmark programs can supply their own launcher. */
    val type: String = "game",
) {
    val isAio: Boolean get() = type == AioGraphicsTest.GAME_TYPE
    val canApplyToGame: Boolean get() = type == "game"

    fun toJson(): JSONObject = JSONObject().put("path", shortcutPath).put("name", name).put("args", args)
        .put("warmup", warmup).put("measure", measure).put("type", type)

    companion object {
        fun from(o: JSONObject?) = o?.optString("path")?.takeIf { it.isNotEmpty() }?.let {
            BenchGame(it, o.optString("name"), o.optString("args"), o.optInt("warmup", 15), o.optInt("measure", 45), o.optString("type", "game"))
        }

        /** Measuring until the game quits (a benchmark that ends by itself). */
        const val UNTIL_END = 0

        /** The preset for a game's .exe (or its name), null when none is known. */
        fun presetFor(exe: String, name: String): BenchPreset? {
            val e = exe.lowercase()
            return BenchPreset.ALL.firstOrNull { it.exe.matches(e) }
                ?: BenchPreset.ALL.firstOrNull { p -> p.title.lowercase().let { t -> name.lowercase().let { n -> n.isNotBlank() && (t.contains(n) || n.contains(t)) } } }
        }
    }
}

private fun translatorLabel(emulator: String, version: String): String = when (emulator) {
    "FEXCore" -> "FEX $version"
    "Box64" -> "Box64 $version"
    Cross86Runtime.EMULATOR -> "Cross86 $version (experimental)"
    else -> "$emulator $version"
}

private fun Combo.emulatorSelection() =
    if (emulator == Cross86Runtime.EMULATOR) Cross86Runtime.selection(emulatorVersion) else emulator

private fun putEmulator(extras: MutableMap<String, String>, combo: Combo) {
    extras["emulator"] = combo.emulatorSelection()
    when (combo.emulator) {
        "FEXCore" -> extras["fexcoreVersion"] = combo.emulatorVersion
        "Box64" -> extras["box64Version"] = combo.emulatorVersion
    }
}

/**
 * A game's own benchmark started from the command line (no taps in its menu). Arguments as the
 * Phoronix Test Suite runs them (Tomb Raider's checked in YurNLator). [untilEnd]: the benchmark
 * quits by itself, so the whole run is measured (a fixed window cut it at different points).
 */
data class BenchPreset(val title: String, val exe: Regex, val args: String, val untilEnd: Boolean, val note: String = "") {
    companion object {
        private const val HITMAN = "-SKIP_LAUNCHER -ao START_BENCHMARK true -ao BENCHMARK_SCENE_INDEX 1 -ao AUTO_QUIT_ENGINE 120 " +
            "ConsoleCmd EnableFPSLimiter 0 -ao FullScreen 1 ConsoleCmd settings_vsync 0"
        val ALL = listOf(
            BenchPreset("Tomb Raider (2013)", Regex("tombraider\\.exe"), "-benchmark", true),
            BenchPreset("Grand Theft Auto V", Regex("(gta5|playgtav)\\.exe"), "-benchmark -frameLimit 0", true),
            BenchPreset("Cyberpunk 2077", Regex("cyberpunk2077\\.exe"), "--launcher-skip -benchmark -skipStartScreen", true),
            BenchPreset("Hitman 3", Regex("hitman3\\.exe"), HITMAN, true),
            BenchPreset("Hitman 2", Regex("hitman2\\.exe"), HITMAN, true),
            BenchPreset("Batman: Arkham Knight", Regex("batmanak\\.exe"),
                "batentry?Area=UnderAce_A4,CityZ_08,CityZ_07,BatEntry__Benchmark_ChJ7_Bm?Chapters=0,A0,B0,C0,D0,E0,F0,G0,H0,I0,J7,K0,L0,M0,N0,O0,P0,Q0,R0,S0,T0,U0,V0,W0,X0,Y0,Z0,_F0,_G0,_K0,_M0?NoLevelOffsets?NoFadeIn?Start=BMAK_Benchmark_Start", true),
            BenchPreset("Batman: Arkham Origins", Regex("batmanorigins\\.exe"), "Benchmark", true),
            BenchPreset("DiRT Rally 2.0", Regex("dirtrally2\\.exe"), "-benchmark", true),
            BenchPreset("F1 2021", Regex("f1_2021(_dx12)?\\.exe"), "-benchmark example_benchmark.xml", true),
            BenchPreset("F1 22", Regex("f1_22(_dx12)?\\.exe"), "-benchmark example_benchmark.xml", true),
            BenchPreset("Strange Brigade", Regex("strangebrigade(_dx12)?\\.exe"), "-benchmark", true),
            BenchPreset("Ashes of the Singularity: Escalation", Regex("ashes.*\\.exe"), "-nolauncher -benchmark benchfinal", true),
            BenchPreset("Source games (CS:S, HL2…)", Regex("hl2\\.exe"), "+timedemoquit bench", true,
                "Record a demo once: \"record bench\", play 1–2 min, \"stop\" in the console."),
            BenchPreset("Counter-Strike: GO / 2", Regex("(csgo|cs2)\\.exe"), "+timedemoquit bench +fps_max 0", true,
                "Record a demo once: \"record bench\", play 1–2 min, \"stop\" in the console."),
        )
    }
}

data class BenchState(
    val containerId: Int,
    val combos: List<Combo>,
    val next: Int,
    val running: Boolean,
    /** A run was launched and its outcome not read yet. */
    val awaiting: Boolean,
    val results: List<RunResult>,
    val tempBefore: Float = 0f,
    /** Confirmation series: longer phases (YurNBench --long), each bundle several times, cooling down in between. */
    val long: Boolean = false,
    /** Temperatures when the series started: the cooling target. */
    val baseBattery: Float = 0f,
    val baseCpu: Int = -1,
    /** Vulkan wrapper for the whole series (like Proton): "" = the container's. */
    val wrapper: String = "",
    /** A game instead of YurNBench; null = YurNBench. */
    val game: BenchGame? = null,
    /** Identifies the app process that launched the pending test. */
    val runProcess: String = "",
    val logs: SessionLogs = SessionLogs.DISABLED,
    val historyRecorded: Boolean = false,
) {
    internal fun lostRunProcess(currentProcess: String): Boolean = awaiting && runProcess != currentProcess

    fun toJson(): JSONObject = JSONObject().put("containerId", containerId).put("next", next).put("running", running)
        .put("awaiting", awaiting).put("tempBefore", tempBefore.toDouble()).put("long", long)
        .put("baseBattery", baseBattery.toDouble()).put("baseCpu", baseCpu).put("wrapper", wrapper)
        .put("game", game?.toJson()).put("runProcess", runProcess).put("logs", logs.toJson()).put("historyRecorded", historyRecorded)
        .put("combos", JSONArray().apply { combos.forEach { put(it.toJson()) } })
        .put("results", JSONArray().apply { results.forEach { put(it.toJson()) } })

    companion object {
        fun from(o: JSONObject): BenchState {
            val c = o.optJSONArray("combos") ?: JSONArray()
            val r = o.optJSONArray("results") ?: JSONArray()
            return BenchState(
                o.optInt("containerId"), (0 until c.length()).map { Combo.from(c.getJSONObject(it)) }, o.optInt("next"),
                o.optBoolean("running"), o.optBoolean("awaiting"), (0 until r.length()).map { RunResult.from(r.getJSONObject(it)) },
                o.optDouble("tempBefore", 0.0).toFloat(), o.optBoolean("long"),
                o.optDouble("baseBattery", 0.0).toFloat(), o.optInt("baseCpu", -1), o.optString("wrapper"),
                BenchGame.from(o.optJSONObject("game")), o.optString("runProcess"),
                SessionLogs.fromJson(o.optJSONObject("logs")), o.optBoolean("historyRecorded"),
            )
        }
    }
}

/**
 * A bundle that doesn't work on this phone with this Proton. Blank fields match anything:
 * a driver + DXVK pair that can't create a D3D11 device fails with every FEX / Box64, so it's
 * stored without them; other failures (crash, hang, no start) are stored for the exact bundle.
 */
data class Conflict(
    val proton: String, val driver: String, val dxvk: String, val emulator: String, val emulatorVersion: String,
    val reason: String, val date: Long, val api: String = Combo.API11, val vkd3d: String = "",
    val sceneRepeats: Int = 0, val fexPreset: String = "", val boxPreset: String = "", val sceneVersion: Int = 0,
    val gpuDeviceError: Boolean = false, val source: String = "", val wrapper: String = "",
    val crossPreset: String = "", val optionKey: String = "",
) {
    fun matches(proton: String, c: Combo): Boolean = !gpuDeviceError && optionKey == c.optionKey && this.proton == proton && api == c.api && sceneVersion == c.sceneVersion &&
        (driver.isEmpty() || driver == c.driverId) &&
        (if (c.dx12) vkd3d.isEmpty() || vkd3d == c.vkd3d else dxvk.isEmpty() || dxvk == c.dxvk) &&
        (emulator.isEmpty() || (emulator == c.emulator && emulatorVersion == c.emulatorVersion &&
            sceneRepeats == c.sceneRepeats && fexPreset == c.fexPreset && boxPreset == c.boxPreset && crossPreset == c.crossPreset))

    val label: String get() = listOfNotNull(
        source.takeIf { it.isNotBlank() },
        if (api == Combo.API12) "DX12" else null,
        driver.takeIf { it.isNotEmpty() },
        wrapper.takeIf { it.isNotBlank() },
        if (api == Combo.API12) vkd3d.takeIf { it.isNotEmpty() }?.let { "VKD3D $it" } else dxvk.takeIf { it.isNotEmpty() }?.let { "DXVK $it" },
        emulator.takeIf { it.isNotEmpty() }?.let { translatorLabel(it, emulatorVersion) },
    ).joinToString(" · ") + if (!gpuDeviceError && emulator.isEmpty()) " (any FEX / Box64)" else ""

    fun toJson(): JSONObject = JSONObject().put("proton", proton).put("driver", driver).put("dxvk", dxvk)
        .put("emulator", emulator).put("emulatorVersion", emulatorVersion).put("reason", reason).put("date", date)
        .put("api", api).put("vkd3d", vkd3d)
        .put("sceneRepeats", sceneRepeats).put("crossPreset", crossPreset).put("fexPreset", fexPreset).put("boxPreset", boxPreset).put("sceneVersion", sceneVersion)
        .put("optionKey", optionKey).put("gpuDeviceError", gpuDeviceError).put("source", source).put("wrapper", wrapper)

    companion object {
        fun from(o: JSONObject) = Conflict(o.optString("proton"), o.optString("driver"), o.optString("dxvk"),
            o.optString("emulator"), o.optString("emulatorVersion"), o.optString("reason"), o.optLong("date"),
            o.optString("api").ifEmpty { Combo.API11 }, o.optString("vkd3d"),
            o.optInt("sceneRepeats"), o.optString("fexPreset"), o.optString("boxPreset"), o.optInt("sceneVersion"),
            o.optBoolean("gpuDeviceError"), o.optString("source"), o.optString("wrapper"), o.optString("crossPreset"), o.optString("optionKey"))
    }
}

object Bench {
    private const val TAG = "BundleFinder"
    private const val EXTRA_CUBE_MODE = "yurn_cube_mode"
    private const val EXTRA_CUBE_COMBO = "yurn_cube_combo"
    const val EXTRA_VULKAN = "ydc_vulkan"
    const val EXTRA_BENCH = "yurn_bench"
    const val EXTRA_STACK_LABEL = "yurn_bench_stack"
    const val EXTRA_GAME_WARMUP = "yurn_bench_warmup"
    const val EXTRA_GAME_MEASURE = "yurn_bench_measure"
    private const val BENCH_DIR = "yurnbench"
    const val INTERRUPTED = "interrupted"
    private val processId = UUID.randomUUID().toString()

    fun ownsPendingRun(context: Context): Boolean =
        load(context)?.let { it.awaiting && !it.lostRunProcess(processId) } == true

    fun dir(context: Context) = File(context.filesDir, "bench").apply { mkdirs() }
    private fun stateFile(context: Context) = File(dir(context), "state.json")
    fun outcomeFile(context: Context) = File(dir(context), "outcome.json")

    fun load(context: Context): BenchState? = runCatching { BenchState.from(JSONObject(stateFile(context).readText())) }.getOrNull()

    fun save(context: Context, s: BenchState) = writeJson(stateFile(context), s.toJson().toString())

    private fun writeJson(file: File, json: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(json.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    fun stopSeries(context: Context) {
        load(context)?.let { finishSeries(context, it) }
    }

    fun clear(context: Context) {
        stopSeries(context)
        AtomicFile(stateFile(context)).delete()
        outcomeFile(context).delete()
    }

    private fun finishSeries(context: Context, state: BenchState) {
        if (!state.historyRecorded && state.combos.none { it.vulkan }) recordHistory(context, state)
        save(context, state.copy(running = false, awaiting = false, runProcess = "", historyRecorded = true))
    }

    private fun advanceSeries(context: Context, state: BenchState): Boolean {
        if (state.running && state.next < state.combos.size) {
            save(context, state)
            return true
        }
        finishSeries(context, state)
        return false
    }

    // ── known conflicts (kept across series; "Clear results" doesn't touch them) ──────────────

    private fun conflictFile(context: Context) = File(dir(context), "conflicts.json")

    fun conflicts(context: Context): List<Conflict> = runCatching {
        val a = JSONArray(conflictFile(context).readText())
        (0 until a.length()).map { Conflict.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun saveConflicts(context: Context, list: List<Conflict>) =
        writeJson(conflictFile(context), JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())

    fun forgetConflicts(context: Context) { conflictFile(context).delete() }

    fun forgetConflict(context: Context, c: Conflict) = saveConflicts(context, conflicts(context).filter { it != c })

    fun conflictFor(list: List<Conflict>, proton: String, combo: Combo): Conflict? = list.firstOrNull { it.matches(proton, combo) }

    /** Records why [run] failed, as narrowly as the failure says. */
    private fun recordConflict(context: Context, proton: String, run: RunResult) {
        val c = run.combo
        // No D3D11 device / shaders / buffers: the driver and DXVK don't work together, whatever FEX does.
        val pair = run.status == "failed" && listOf("D3D11CreateDevice", "D3D12CreateDevice", "Create", "D3D12Serialize", "IDXGISwapChain",
            "GetBuffer", "shader", "buffers", "upload buffer").any { run.detail.startsWith(it) }
        val now = System.currentTimeMillis() / 1000
        val dxvk = if (c.dx12) "" else c.dxvk
        val conflict = if (pair) Conflict(proton, c.driverId, dxvk, "", "", run.detail, now, c.api, c.vkd3d, sceneVersion = c.sceneVersion, optionKey = c.optionKey)
        else Conflict(proton, c.driverId, dxvk, c.emulator, c.emulatorVersion,
            "${run.status}${run.phase.takeIf { it.isNotBlank() }?.let { " in $it" } ?: ""}: ${run.detail}", now, c.api, c.vkd3d,
            c.sceneRepeats, c.fexPreset, c.boxPreset, c.sceneVersion, crossPreset = c.crossPreset, optionKey = c.optionKey)
        val list = conflicts(context)
        if (list.none { it.matches(proton, c) && it.emulator.isEmpty() == conflict.emulator.isEmpty() }) saveConflicts(context, list + conflict)
    }

    fun recordGpuDeviceError(context: Context, proton: String, driver: String, wrapper: String,
                             dxvk: String, vkd3d: String, source: String, detail: String) {
        val conflict = Conflict(proton, driver, dxvk, "", "", detail, System.currentTimeMillis() / 1000,
            api = if (vkd3d.isNotBlank()) Combo.API12 else Combo.API11, vkd3d = vkd3d,
            gpuDeviceError = true, source = source, wrapper = wrapper)
        runCatching { saveConflicts(context, conflicts(context) + conflict) }
            .onFailure { Log.e(TAG, "Could not save GPU conflict", it) }
    }

    // A live Cube has no queue entry or measured score. Retain the launch choices even
    // if DXVK failed before the driver/API sniffers received a complete banner.
    fun recordCubeGpuError(context: Context, intent: Intent, container: Container?, wrapper: String,
                           detail: String): Boolean {
        val raw = intent.getStringExtra(EXTRA_CUBE_COMBO) ?: return false
        val selected = runCatching { Combo.from(JSONObject(raw)) }.getOrNull() ?: return false
        val mode = CubeMode.values().firstOrNull { it.name == intent.getStringExtra(EXTRA_CUBE_MODE) }
        val title = listOfNotNull(AioGraphicsTest.TITLE, mode?.tag).joinToString(" · ")
        val combo = selected.withWrapperForHistory(wrapper)
        val proton = container?.getWineVersion().orEmpty()
        recordGpuDeviceError(context, proton, combo.driverLabel.ifBlank { combo.driverId },
            combo.wrapperLabel, combo.dxvk, if (combo.dx12) combo.vkd3d else "", title, detail)
        val run = RunResult(combo, GpuDeviceError.STATUS, detail, "", 0.0, 0.0,
            Phase(0.0, 0.0, 0), Phase(0.0, 0.0, 0), 0.0, 0f, temperature(context),
            telemetry = JSONObject().put("gameName", title).put("game", true).put("cubeMode", mode?.tag))
        logRun(context, run, proton, container?.getName().orEmpty(), false)
        return true
    }

    private fun Combo.withWrapperForHistory(inherited: String): Combo {
        val id = wrapper.ifBlank { inherited }
        return copy(wrapper = id, wrapperLabel = wrapperLabel.ifBlank { id })
    }

    /** Stop before the activity returns so a watchdog outcome cannot restart the queue. */
    @Synchronized
    fun stopForGpuDeviceError(context: Context, container: Container?, detail: String, wrapper: String): Boolean {
        val s = load(context) ?: return false
        if (!s.awaiting) return s.results.lastOrNull()?.let { it.status == GpuDeviceError.STATUS && it.detail == detail } == true
        return stopPendingRun(context, s, container, GpuDeviceError.STATUS, detail, wrapper)
    }

    private fun stopPendingRun(context: Context, s: BenchState, container: Container?, status: String,
                               detail: String, wrapper: String = ""): Boolean {
        val selected = s.combos.getOrNull(s.next) ?: return false
        val combo = if (status == GpuDeviceError.STATUS) {
            selected.withWrapperForHistory(wrapper.ifBlank { s.wrapper })
        } else selected
        val run = RunResult(combo, status, detail, "", 0.0, 0.0,
            Phase(0.0, 0.0, 0), Phase(0.0, 0.0, 0), 0.0, s.tempBefore, temperature(context))
        save(context, s.copy(running = false, awaiting = false, runProcess = "", next = s.next + 1, results = s.results + run))
        val proton = container?.getWineVersion().orEmpty()
        if (status == GpuDeviceError.STATUS) {
            recordGpuDeviceError(context, proton, combo.driverLabel.ifBlank { combo.driverId },
                combo.wrapperLabel, combo.dxvk, if (combo.dx12) combo.vkd3d else "",
                s.game?.name ?: if (combo.vulkan) YdcVulkan.TITLE else "YurNBench", detail)
        }
        if (combo.vulkan) {
            container?.let { File(benchFolder(it), YdcVulkan.EXE).delete() }
            saveDiagnostic(context, run)
        }
        s.game?.let { run.telemetry.put("gameName", it.name).put("game", true) }
        logRun(context, run, proton, container?.getName().orEmpty(), s.long)
        return true
    }

    /** The folder YurNBench runs from and writes into: the container's C:\yurnbench. */
    fun benchFolder(container: Container) = File(container.getRootDir(), ".wine/drive_c/$BENCH_DIR")

    /** Battery temperature in °C (always readable; the SoC sensors often aren't). */
    fun temperature(context: Context): Float = runCatching {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    }.getOrDefault(0f)

    private fun writeConfig(config: String, key: String, value: String, sep: Char): String {
        val out = ArrayList<String>()
        var found = false
        config.split(sep).filter { it.isNotBlank() }.forEach { t ->
            val i = t.indexOf('=')
            if (i > 0 && t.substring(0, i).trim() == key) { out += "$key=$value"; found = true } else out += t.trim()
        }
        if (!found) out += "$key=$value"
        return out.joinToString(sep.toString())
    }

    @Synchronized
    fun cancelVulkan(context: Context, container: Container?) {
        val state = load(context) ?: return
        if (state.awaiting && state.combos.getOrNull(state.next)?.vulkan == true)
            stopPendingRun(context, state, container, "cancelled", uiStr(R.string.ydc_stopped))
    }

    /** Stage the selected Windows benchmark and write its temporary shortcut. */
    private fun prepare(context: Context, container: Container, combo: Combo, long: Boolean, wrapper: String, logs: SessionLogs): File {
        val folder = benchFolder(container).apply { mkdirs() }
        listOf("status.json", "result.json", "status.tmp", "result.tmp").forEach {
            java.nio.file.Files.deleteIfExists(File(folder, it).toPath())
        }
        val name = if (combo.vulkan) YdcVulkan.EXE else "yurnbench.exe"
        if (combo.vulkan) YdcVulkan.prepare(context, folder, combo.workload, combo.vkOption)
        else context.assets.open("yurnbench/yurnbench.exe").use { input ->
            File(folder, name).outputStream().use { input.copyTo(it) }
        }

        val dxwrapper = container.getDXWrapper().takeIf { it.contains("dxvk") } ?: "dxvk+vkd3d"
        val shortcut = File(dir(context), "run.desktop")
        val extras = linkedMapOf(
            "graphicsDriverConfig" to writeConfig(combo.advanced["graphicsDriverConfig"] ?: container.getGraphicsDriverConfig(), "version", combo.driverId, ';').let {
                if (wrapper.isNotEmpty()) writeConfig(it, "wrapper", wrapper, ';') else it
            },
            "dxwrapper" to dxwrapper,
            "dxwrapperConfig" to writeConfig(combo.advanced["dxwrapperConfig"] ?: container.getDXWrapperConfig(), "version", combo.dxvk, ',').let {
                val unlimited = writeConfig(it, "framerate", "0", ',')
                if (combo.dx12) writeConfig(unlimited, "vkd3dVersion", combo.vkd3d, ',') else unlimited
            },
            "hudMode" to "0",
            "rendererSwapRB" to "0",
            "cpuList" to Container.getFallbackCPUList(),
            "cpuListWoW64" to Container.getFallbackCPUList(),
            "syncCpuTopology" to "1",
            "execArgs" to listOfNotNull(if (combo.dx12) "--dx12" else null, if (long) "--long" else null).joinToString(" "),
            // The same 16:9 screen on every device (tablets, 20:9 phones, a container set to another
            // size): the picture fills the display as a game would, and scores stay comparable.
            "screenSize" to "1920x1080",
            "emulator" to combo.emulator,
        )
        if (combo.vulkan) {
            extras.remove("dxwrapper")
            extras.remove("dxwrapperConfig")
        }
        extras.putAll(combo.advanced - "graphicsDriverConfig" - "dxwrapperConfig")
        putEmulator(extras, combo)
        if (combo.fexPreset.isNotEmpty()) extras["fexcorePreset"] = combo.fexPreset
        if (combo.crossPreset.isNotEmpty()) extras["cross86Preset"] = combo.crossPreset
        if (combo.boxPreset.isNotEmpty()) extras["box64Preset"] = combo.boxPreset
        putFreq(extras, combo)
        extras.putAll(logs.shortcutExtras())
        // The guest sees the active container's home as /home/xuser.
        val guestExe = "/home/xuser/.wine/drive_c/$BENCH_DIR/$name"
        val text = buildString {
            append("[Desktop Entry]\nName=${if (combo.vulkan) YdcVulkan.TITLE else "YurNBench"}\nExec=env WINEPREFIX=\"/home/xuser/.wine\" wine \"$guestExe\"\nType=Application\n")
            append("container_id:${container.id}\n\n[Extra Data]\n")
            extras.forEach { (k, v) -> append("$k=$v\n") }
        }
        FileUtils.writeString(shortcut, text)
        return shortcut
    }

    /**
     * The run's shortcut for a game: the game's own .desktop with the bundle's driver / wrapper /
     * DXVK / emulator over its settings and benchmark arguments after its own. Timed games use our
     * HUD to measure frames; the AIO cube is a normal open app with HUD disabled. Written as text:
     * Shortcut.putExtra("hudMode") would change the container's HUD too.
     */
    private fun prepareGame(context: Context, container: Container, combo: Combo, game: BenchGame, wrapper: String, logs: SessionLogs): File {
        val entry = ArrayList<String>()
        val extras = LinkedHashMap<String, String>()
        if (game.isAio) {
            val guestExe = AioGraphicsTest.install(context, container, AioGraphicsTest.is64Bit(game.shortcutPath))
            entry += "[Desktop Entry]"
            entry += "Name=${AioGraphicsTest.TITLE}"
            entry += "Exec=env WINEPREFIX=\"/home/xuser/.wine\" wine \"$guestExe\""
            entry += "Type=Application"
            entry += "container_id:${container.id}"
        } else {
            val src = File(game.shortcutPath)
            var section = ""
            src.readLines().forEach { raw ->
                val line = raw.trim()
                if (line.startsWith("[")) { section = line; return@forEach }
                if (line.isEmpty()) return@forEach
                if (section == "[Extra Data]") {
                    val i = line.indexOf('=')
                    if (i > 0) extras[line.substring(0, i)] = line.substring(i + 1)
                } else entry += line
            }
        }
        extras.putAll(combo.advanced)
        val gdc = extras["graphicsDriverConfig"]?.takeIf { it.isNotBlank() } ?: container.getGraphicsDriverConfig()
        val dxc = extras["dxwrapperConfig"]?.takeIf { it.isNotBlank() } ?: container.getDXWrapperConfig()
        extras["graphicsDriverConfig"] = writeConfig(gdc, "version", combo.driverId, ';').let {
            if (wrapper.isNotEmpty()) writeConfig(it, "wrapper", wrapper, ';') else it
        }
        extras["dxwrapper"] = if (game.isAio) {
            if (combo.dxvk.equals("None", true) && combo.vkd3d.equals("None", true)) "wined3d" else "dxvk+vkd3d"
        } else (extras["dxwrapper"] ?: container.getDXWrapper()).takeIf { it.contains("dxvk") } ?: "dxvk+vkd3d"
        extras["dxwrapperConfig"] = writeConfig(dxc, "version", combo.dxvk, ',').let {
            if (game.isAio || combo.dx12) writeConfig(it, "vkd3dVersion", combo.vkd3d, ',') else it
        }
        putEmulator(extras, combo)
        extras["screenSize"] = combo.advanced["screenSize"] ?: "1920x1080"
        if (game.isAio) {
            val mode = CubeMode.values().firstOrNull { it.args == game.args } ?: CubeMode.IMGUI
            if (mode.args.isNotEmpty()) extras["execArgs"] = mode.args
            // Preserve the container settings. Use normal D3D11 barriers for Mali compatibility runs.
            if (mode != CubeMode.IMGUI && com.winlator.cmod.core.MaliCompat.active(context)) {
                extras["dxwrapperConfig"] = writeConfig(extras.getValue("dxwrapperConfig"), "maliTweaks", "0", ',')
            }
        } else extras["execArgs"] = listOf(extras["execArgs"].orEmpty(), game.args).filter { it.isNotBlank() }.joinToString(" ")
        // The live Bannerlator cube is a normal app session; keep the benchmark HUD for games only.
        extras["hudMode"] = if (game.isAio) "0" else "2"
        if (combo.fexPreset.isNotEmpty()) extras["fexcorePreset"] = combo.fexPreset
        if (combo.crossPreset.isNotEmpty()) extras["cross86Preset"] = combo.crossPreset
        if (combo.boxPreset.isNotEmpty()) extras["box64Preset"] = combo.boxPreset
        putFreq(extras, combo)
        extras.putAll(logs.shortcutExtras())
        val shortcut = File(dir(context), "run.desktop")
        FileUtils.writeString(shortcut, buildString {
            append("[Desktop Entry]\n")
            entry.forEach { append(it).append('\n') }
            append("\n[Extra Data]\n")
            extras.forEach { (k, v) -> append("$k=$v\n") }
        })
        return shortcut
    }

    /** Opens the AIO cube as a normal application; it stays open until the user exits it. */
    internal fun launchBannerlatorCube(activity: Activity, container: Container, combo: Combo, x64: Boolean,
                                      mode: CubeMode, logs: SessionLogs) {
        val game = BenchGame(
            if (x64) AioGraphicsTest.X64_PATH else AioGraphicsTest.X86_PATH,
            AioGraphicsTest.TITLE, mode.args, 0, 0, AioGraphicsTest.GAME_TYPE
        )
        val shortcut = prepareGame(activity, container, combo, game, combo.wrapper, logs)
        activity.startActivity(Intent(activity, XServerDisplayActivity::class.java)
            .putExtra("container_id", container.id)
            .putExtra("shortcut_path", shortcut.path)
            .putExtra(EXTRA_CUBE_MODE, mode.name)
            .putExtra(EXTRA_CUBE_COMBO, combo.toJson().toString())
            .putExtra("shortcut_name", AioGraphicsTest.TITLE))
    }

    /**
     * A clock-search run: its limits as the shortcut's (PerfSession applies them), and the
     * "CPU / GPU at max clock" switches off for it (they pin the same nodes to the top).
     */
    private fun putFreq(extras: MutableMap<String, String>, combo: Combo) {
        if (combo.freq.isEmpty()) return
        extras[com.winlator.cmod.session.PerfSession.FREQ_PROFILE] = if (combo.freq == Combo.FREQ_SYSTEM) "" else combo.freq
        extras[com.winlator.cmod.perf.PerfRootApplier.KEY_CPU_FREQ_LOCK] = "0"
        extras[com.winlator.cmod.perf.PerfRootApplier.KEY_GPU_CLOCK_LOCK] = "0"
    }

    /**
     * Clock variants for a search: no limits, the GPU ceiling at about 85 % and 70 %, a ceiling for
     * the faster CPU clusters at about 80 % (alone and with the higher GPU ceiling), a floor for
     * them at about 75 % (the budget goes to the CPU), and the floor with each GPU ceiling.
     * Code -> label.
     */
    fun freqVariants(clusters: List<com.winlator.cmod.perf.FreqTuner.Cluster>, gpu: com.winlator.cmod.perf.FreqTuner.Gpu?): List<Pair<String, String>> {
        fun near(steps: List<Int>, share: Double) = steps.minByOrNull { kotlin.math.abs(it - steps.last() * share) } ?: steps.last()
        val out = ArrayList<Pair<String, String>>()
        out += Combo.FREQ_SYSTEM to uiStr(R.string.l_frq_v_system)
        val gpuCaps = gpu?.let { g -> listOf(0.85, 0.70).map { near(g.steps, it) }.distinct().filter { it < g.steps.last() } }.orEmpty()
        // The slowest cluster (efficiency cores) keeps its own range.
        val fast = if (clusters.size > 1) clusters.drop(1) else clusters
        val floors = fast.associate { it.policy to near(it.steps, 0.75) }
        val floorLabel = uiStr(R.string.l_frq_v_floor, String.format(java.util.Locale.US, "%.1f", (floors.values.minOrNull() ?: 0) / 1_000_000.0))
        val floorCpu = floors.mapValues { com.winlator.cmod.perf.FreqTuner.Range(min = it.value) }
        for (cap in gpuCaps) out += com.winlator.cmod.perf.FreqTuner.Profile(gpu = com.winlator.cmod.perf.FreqTuner.Range(max = cap)).encode() to
            uiStr(R.string.l_frq_v_gpu, cap)
        // A CPU ceiling (~80 % on the faster clusters): less heat, so thermal-engine leaves the GPU
        // higher (on a hot phone the GPU drops to its thermal floor whatever the CPU floor).
        val caps = fast.associate { it.policy to near(it.steps, 0.80) }
        val capLabel = uiStr(R.string.l_frq_v_ceiling, String.format(java.util.Locale.US, "%.1f", (caps.values.maxOrNull() ?: 0) / 1_000_000.0))
        val capCpu = caps.mapValues { com.winlator.cmod.perf.FreqTuner.Range(max = it.value) }
        if (caps.isNotEmpty()) {
            out += com.winlator.cmod.perf.FreqTuner.Profile(cpu = capCpu).encode() to capLabel
            gpuCaps.firstOrNull()?.let { cap ->
                out += com.winlator.cmod.perf.FreqTuner.Profile(capCpu, com.winlator.cmod.perf.FreqTuner.Range(max = cap)).encode() to
                    "$capLabel · " + uiStr(R.string.l_frq_v_gpu, cap)
            }
        }
        if (floors.isNotEmpty()) {
            out += com.winlator.cmod.perf.FreqTuner.Profile(cpu = floorCpu).encode() to floorLabel
            for (cap in gpuCaps) out += com.winlator.cmod.perf.FreqTuner.Profile(floorCpu, com.winlator.cmod.perf.FreqTuner.Range(max = cap)).encode() to
                "$floorLabel · " + uiStr(R.string.l_frq_v_gpu, cap)
        }
        return out
    }

    /** Makes [combo] the game's own settings (its shortcut). */
    fun applyToGame(game: BenchGame, combo: Combo): Boolean = runCatching {
        val f = File(game.shortcutPath)
        val lines = f.readLines().toMutableList()
        fun get(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
        fun set(key: String, value: String) {
            val i = lines.indexOfFirst { it.startsWith("$key=") }
            if (i >= 0) lines[i] = "$key=$value"
            else {
                if (lines.none { it.trim() == "[Extra Data]" }) { lines += ""; lines += "[Extra Data]" }
                lines += "$key=$value"
            }
        }
        get("graphicsDriverConfig")?.let { gdc ->
            set("graphicsDriverConfig", writeConfig(gdc, "version", combo.driverId, ';').let {
                if (combo.wrapper.isNotEmpty()) writeConfig(it, "wrapper", combo.wrapper, ';') else it
            })
        }
        get("dxwrapperConfig")?.let { dxc ->
            set("dxwrapperConfig", writeConfig(dxc, "version", combo.dxvk, ',').let {
                if (combo.dx12) writeConfig(it, "vkd3dVersion", combo.vkd3d, ',') else it
            })
        }
        if (combo.fexPreset.isNotEmpty()) set("fexcorePreset", combo.fexPreset)
        if (combo.boxPreset.isNotEmpty()) set("box64Preset", combo.boxPreset)
        if (combo.crossPreset.isNotEmpty()) set("cross86Preset", combo.crossPreset)
        set("emulator", combo.emulatorSelection())
        when (combo.emulator) {
            "FEXCore" -> set("fexcoreVersion", combo.emulatorVersion)
            "Box64" -> set("box64Version", combo.emulatorVersion)
        }
        if (combo.freq.isNotEmpty()) {
            set(com.winlator.cmod.session.PerfSession.FREQ_PROFILE, if (combo.freq == Combo.FREQ_SYSTEM) "" else combo.freq)
            if (combo.freq != Combo.FREQ_SYSTEM) {
                // The limits replace "CPU / GPU at max clock" for this game (those pin the floor to the top).
                set(com.winlator.cmod.perf.PerfRootApplier.KEY_CPU_FREQ_LOCK, "0")
                set(com.winlator.cmod.perf.PerfRootApplier.KEY_GPU_CLOCK_LOCK, "0")
            }
        }
        f.writeText(lines.joinToString("\n", postfix = "\n"))
        true
    }.getOrDefault(false)

    /** Starts the series' next run; false when there is none (the series is then marked finished). */
    fun launchNext(activity: Activity): Boolean {
        val saved = load(activity) ?: return false
        if (saved.awaiting) return false
        val pending = saved.combos.getOrNull(saved.next)
        val s = if (saved.game == null && pending != null && !pending.vulkan && pending.sceneVersion < Combo.SCENE_VERSION) {
            val prefix = saved.combos.take(saved.next)
            val remaining = saved.combos.drop(saved.next)
                .map { it.copy(sceneRepeats = 1, sceneVersion = Combo.SCENE_VERSION) }
                .let { if (saved.long) it else it.distinctBy(Combo::key) }
            saved.copy(combos = prefix + remaining)
        } else saved
        if (!s.running || s.next >= s.combos.size) {
            finishSeries(activity, s)
            return false
        }
        val container = ContainerManager(activity).getContainerById(s.containerId) ?: run {
            save(activity, s.copy(running = false)); return false
        }
        val combo = s.combos[s.next]
        val proton = container.getWineVersion().orEmpty()
        (if (s.game == null && !combo.vulkan) conflictFor(conflicts(activity), proton, combo) else null)?.let { known ->
            save(activity, s.copy(next = s.next + 1, results = s.results + RunResult(combo, "skipped", "known conflict: ${known.reason}", "",
                0.0, 0.0, Phase(0.0, 0.0, 0), Phase(0.0, 0.0, 0), 0.0, 0f, 0f)))
            return launchNext(activity)
        }
        val shortcut = try { if (s.game != null) prepareGame(activity, container, combo, s.game, combo.wrapper.ifEmpty { s.wrapper }, s.logs) else
            prepare(activity, container, combo, s.long, combo.wrapper.ifEmpty { s.wrapper }, s.logs) } catch (e: Exception) {
            Log.e(TAG, "prepare", e)
            save(activity, s.copy(results = s.results + RunResult(combo, "failed", "couldn't prepare: ${e.message}", "", 0.0, 0.0,
                Phase(0.0, 0.0, 0), Phase(0.0, 0.0, 0), 0.0, 0f, 0f), next = s.next + 1))
            return launchNext(activity)
        }
        outcomeFile(activity).delete()
        save(activity, s.copy(awaiting = true, runProcess = processId, tempBefore = temperature(activity)))
        Log.i(TAG, "run ${s.next + 1}/${s.combos.size}: ${combo.label}")
        activity.startActivity(Intent(activity, XServerDisplayActivity::class.java)
            .putExtra("container_id", container.id)
            .putExtra("shortcut_path", shortcut.path)
            .putExtra("shortcut_name", if (s.game != null) "Benchmark · ${s.game.name}" else if (combo.vulkan) YdcVulkan.TITLE else "YurNBench")
            .putExtra(EXTRA_VULKAN, combo.vulkan)
            .putExtra(EXTRA_BENCH, true).apply {
                if (s.game == null) {
                    val translator = translatorLabel(combo.emulator, combo.emulatorVersion)
                    putExtra(EXTRA_STACK_LABEL, listOf(combo.driverLabel, combo.wrapperLabel, combo.layer,
                        translator, combo.presetLabel).filter(String::isNotBlank).joinToString("\n"))
                }
                if (s.game != null) {
                    // The same measuring in a confirmation series: a longer window caught other parts of
                    // a built-in benchmark and the scores didn't match the first series.
                    putExtra(EXTRA_GAME_WARMUP, s.game.warmup)
                    putExtra(EXTRA_GAME_MEASURE, if (s.game.measure == BenchGame.UNTIL_END) -1 else s.game.measure)
                }
            })
        return true
    }

    private fun saveDiagnostic(context: Context, run: RunResult) {
        runCatching {
            File(context.filesDir, "ydc/reports").mkdirs()
            val id = run.combo.reportId.takeIf { it > 0 } ?: System.currentTimeMillis()
            val file = YdcCheckpoint.report(context, id)
            val checkpoints = if (file.isFile) file.readText() else ""
            val text = "${run.combo.label}\n${run.status}\n${run.detail}\n" +
                    "Battery °C: ${run.tempBefore} → ${run.tempAfter}\n${run.telemetry.toString(2)}\n$checkpoints"
            writeJson(file, text)
            YdcCheckpoint.export(context, id, text)
        }.onFailure { Log.w(TAG, "Cannot save Vulkan report", it) }
    }

    /** Back from a run: records its outcome. True when another run should start. */
    @Synchronized
    fun onReturn(context: Context): Boolean {
        val s = load(context) ?: return false
        if (!s.awaiting) {
            if (s.running && s.next >= s.combos.size) finishSeries(context, s)
            return s.running && s.next < s.combos.size
        }
        val container = ContainerManager(context).getContainerById(s.containerId)
        val combo = s.combos.getOrNull(s.next) ?: return false
        val outcome = runCatching { JSONObject(outcomeFile(context).readText()) }.getOrNull()
        val result = container?.takeIf { s.game == null }?.let {
            runCatching { JSONObject(File(benchFolder(it), "result.json").readText()) }.getOrNull()
        }
        val deviceError = listOf(result?.optString("error"), outcome?.optString("detail"))
            .firstOrNull { GpuDeviceError.matches(it) }
        if (deviceError != null) {
            stopPendingRun(context, s, container, GpuDeviceError.STATUS, deviceError)
            Toast.makeText(context, uiStr(R.string.l_gpu_device_error_bench), Toast.LENGTH_LONG).show()
            return false
        }
        if (s.lostRunProcess(processId)) {
            val message = uiStr(R.string.l_bench_run_interrupted)
            stopPendingRun(context, s, container, INTERRUPTED, message)
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            return false
        }
        if (s.game != null) {
            val run = gameRun(context, s, combo, outcome)
            logRun(context, run, container?.getWineVersion().orEmpty(), container?.getName().orEmpty(), s.long)
            val next = s.copy(results = s.results + run, next = s.next + 1, awaiting = false, runProcess = "")
            return advanceSeries(context, next)
        }
        if (combo.vulkan) {
            container?.let { File(benchFolder(it), YdcVulkan.EXE).delete() }
            val diagnostic = result ?: JSONObject()
            val status = when {
                diagnostic.optBoolean("done") && diagnostic.optInt("option", -1) != combo.vkOption -> "failed"
                combo.workload == YdcWorkload.TEXTURE && diagnostic.optBoolean("done") ->
                    YdcWorkload.textureStatus(diagnostic)
                combo.workload.accepts(diagnostic) -> "ok"
                diagnostic.optString("error") == "System memory reserve reached" -> "limited"
                outcome?.optString("status") == "timeout" -> "timeout"
                outcome?.optString("status") == "crash" -> "crash"
                else -> "failed"
            }
            val run = RunResult(combo, status, YdcVulkan.describe(diagnostic, outcome?.optString("detail").orEmpty()),
                diagnostic.optString("adapter"), 0.0, 0.0, Phase(0.0, 0.0, 0), Phase(0.0, 0.0, 0),
                diagnostic.optLong("elapsedMs") / 1000.0, s.tempBefore, temperature(context),
                (outcome?.optJSONObject("telemetry") ?: JSONObject()).put("vulkan", diagnostic),
                diagnostic.optString("stage", outcome?.optString("phase").orEmpty()))
            saveDiagnostic(context, run)
            logRun(context, run, container?.wineVersion.orEmpty(), container?.name.orEmpty(), false)
            finishSeries(context, s.copy(results = s.results + run, next = s.next + 1))
            return false
        }
        val gpuResult = result?.optJSONObject("gpu")
        val gpu = Phase.from(gpuResult)
        val mix = Phase.from(result?.optJSONObject("mix"))
        val actualRepeats = gpuResult?.optInt("reps") ?: 0
        val expectedRepeats = combo.sceneRepeats.coerceAtLeast(1)
        val validationError = when {
            result?.optBoolean("done") != true -> null
            combo.sceneVersion > 0 && result.optInt("version") != combo.sceneVersion -> "Unexpected YurNBench scene version"
            actualRepeats != expectedRepeats -> "expected $expectedRepeats scene repeats, benchmark reported $actualRepeats"
            !gpu.hasValidTiming || gpu.gpuFps <= 0 || gpu.gpuLow1 <= 0 -> "No valid GPU phase timing"
            !mix.hasValidTiming -> "No valid mixed phase timing"
            else -> null
        }
        val error = result?.optString("error").orEmpty()
        val status = when {
            result?.optBoolean("done") == true && validationError == null && error.isBlank() -> "ok"
            result != null || outcome?.optString("status") == "done" -> "failed"
            outcome != null -> outcome.optString("status", "crash")
            else -> "crash"
        }
        val detail = when {
            error.isNotBlank() -> error
            validationError != null -> validationError
            outcome != null -> outcome.optString("detail")
            result != null -> ""
            else -> "the session ended without a result"
        }
        val run = RunResult(
            combo, status, detail, result?.optString("adapter").orEmpty(),
            result?.optJSONObject("cpu")?.optDouble("st", 0.0) ?: 0.0, result?.optJSONObject("cpu")?.optDouble("mt", 0.0) ?: 0.0,
            gpu, mix,
            outcome?.optDouble("seconds", 0.0) ?: 0.0, s.tempBefore, temperature(context),
            (outcome?.optJSONObject("telemetry") ?: JSONObject()).also { t ->
                outcome?.optJSONObject("root")?.let { t.put("root", it) }
                if (actualRepeats > 0) t.put("gpu_reps", actualRepeats)
                result?.optJSONObject("stages")?.let { t.put("stages", it) }
            }, outcome?.optString("phase").orEmpty(),
        )
        // A completed failure can depend on current device state or runtime settings. Only
        // remember startup failures and sessions that crashed or timed out before reporting.
        if (!run.ok && container != null && validationError == null &&
            (result == null || error.contains("(init,"))) {
            recordConflict(context, container.getWineVersion().orEmpty(), run)
        }
        logRun(context, run, container?.getWineVersion().orEmpty(), container?.getName().orEmpty(), s.long)
        val next = s.copy(results = s.results + run, next = s.next + 1, awaiting = false, runProcess = "")
        return advanceSeries(context, next)
    }

    /**
     * A game run's result: the frames measured by the HUD as the CPU+GPU phase (a game loads both).
     * A game that ended by itself during the window (its benchmark quit) counts when 10 s or more
     * were measured. Not recorded as a conflict: a game's failure says nothing about YurNBench runs.
     */
    private fun gameRun(context: Context, s: BenchState, combo: Combo, outcome: JSONObject?): RunResult {
        val g = outcome?.optJSONObject("game")
        val measured = g?.optDouble("measured", 0.0) ?: 0.0
        val st = outcome?.optString("status").orEmpty()
        val status = when {
            st == "done" -> "ok"
            st == "partial" && measured >= 10 -> "ok"
            st == "partial" -> "crash"
            st.isNotEmpty() -> st
            else -> "crash"
        }
        val detail = when {
            st == "partial" && measured >= 10 -> "measured ${measured.toInt()} s, ${g?.optInt("frames") ?: 0} frames, until the game ended"
            st == "partial" -> "the game ended after ${measured.toInt()} s of measuring (under 10 s)"
            outcome != null -> outcome.optString("detail")
            else -> "the session ended without a result"
        }
        val mix = Phase(g?.optDouble("avg", 0.0) ?: 0.0, g?.optDouble("low1", 0.0) ?: 0.0, g?.optInt("frames") ?: 0)
        return RunResult(combo, status, detail, "", 0.0, 0.0, Phase(0.0, 0.0, 0), mix,
            outcome?.optDouble("seconds", 0.0) ?: 0.0, s.tempBefore, temperature(context),
            (outcome?.optJSONObject("telemetry") ?: JSONObject()).also { t ->
                outcome?.optJSONObject("root")?.let { t.put("root", it) }
                g?.optDouble("low01", 0.0)?.let { t.put("game_low01", it) }
                g?.optJSONObject("timing")?.let { t.put("timing", it) }
                t.put("measured", measured)
                t.put("gameName", s.game?.name)
                t.put("partial", st == "partial")
                t.put("game", true)
            }, "game")
    }

    /** CPU temperature in °C, or -1 when the system doesn't show it. */
    fun cpuTemp(): Int = com.winlator.cmod.core.CPUStatus.getCpuTempC()

    /**
     * Whether the phone should cool down before the next run of [s]: the CPU back within 5 °C of
     * where the series started (or under 45 °C), else the battery within 1.5 °C.
     */
    fun tooHot(context: Context, s: BenchState): String? {
        val cpu = cpuTemp()
        if (cpu > 0 && s.baseCpu > 0) return if (cpu > maxOf(s.baseCpu + 5, 45)) "CPU $cpu °C → ${maxOf(s.baseCpu + 5, 45)} °C" else null
        val bat = temperature(context)
        if (bat > 0 && s.baseBattery > 0 && bat > s.baseBattery + 1.5f) return "battery ${"%.1f".format(bat)} °C → ${"%.1f".format(s.baseBattery + 1.5f)} °C"
        return null
    }

    /**
     * Groups repeated runs of the same bundle: mean score and the spread (lowest / highest),
     * best first. Failed runs count against a bundle only when it never succeeded.
     */
    data class Aggregate(val combo: Combo, val runs: List<RunResult>) {
        val ok: List<RunResult> get() = runs.filter { it.ok }
        /** Exact mean (the shown score is rounded; ties are broken on this). */
        val mean: Double get() = ok.takeIf { it.isNotEmpty() }?.map { it.score.toDouble() }?.average() ?: 0.0
        val score: Int get() = mean.toInt()
        val min: Int get() = ok.minOfOrNull { it.score } ?: 0
        val max: Int get() = ok.maxOfOrNull { it.score } ?: 0
        val spreadPercent: Int get() = if (score > 0) (max - min) * 50 / score else 0
        val fullClocks: Double get() = ok.takeIf { it.isNotEmpty() }?.map { it.scoreFullClocks.toDouble() }?.average() ?: 0.0
    }

    /**
     * Best first: the exact mean score; equal means go to the steadier bundle (smaller spread),
     * then to the one that loses less to throttling.
     */
    fun aggregate(results: List<RunResult>): List<Aggregate> =
        results.groupBy { it.combo.key }.map { (_, runs) -> Aggregate(runs.first().combo, runs) }
            .sortedWith(compareByDescending<Aggregate> { it.mean }.thenBy { it.max - it.min }.thenByDescending { it.fullClocks })

    /** Within 1% of [best]: the difference is inside run-to-run noise. */
    fun tie(a: Aggregate, best: Aggregate): Boolean = best.mean > 0 && a !== best && (best.mean - a.mean) <= best.mean * 0.01

    // ── history of series' best bundles ──────────────────────────────────────────────────

    data class HistoryEntry(
        val date: Long, val api: String, val label: String, val score: Int, val spread: Int, val runs: Int,
        val long: Boolean, val proton: String, val container: String, val gpuFps: Double, val mixFps: Double, val bundles: Int,
        val device: String = "",
        val resolution: String = "",
    ) {
        val comparisonKey: String get() = listOf(date, api, label, score, device, resolution).joinToString("|")

        fun toJson(): JSONObject = JSONObject().put("date", date).put("api", api).put("label", label).put("score", score)
            .put("spread", spread).put("runs", runs).put("long", long).put("proton", proton).put("container", container)
            .put("gpuFps", gpuFps).put("mixFps", mixFps).put("bundles", bundles).put("device", device)
            .put("resolution", resolution)

        companion object {
            fun from(o: JSONObject) = HistoryEntry(o.optLong("date"), o.optString("api"), o.optString("label"), o.optInt("score"),
                o.optInt("spread"), o.optInt("runs"), o.optBoolean("long"), o.optString("proton"), o.optString("container"),
                o.optDouble("gpuFps"), o.optDouble("mixFps"), o.optInt("bundles"), o.optString("device"), o.optString("resolution"))
        }
    }

    /** One run of any series, for the test history (files/bench/runs.jsonl, newest last). */
    class LoggedRun(val date: Long, val proton: String, val container: String, val long: Boolean,
                    val device: String, val run: RunResult)

    private fun runsFile(context: Context) = File(dir(context), "runs.jsonl")
    private const val RUNS_MAX = 1500

    private fun logRun(context: Context, run: RunResult, proton: String, container: String, long: Boolean) = runCatching {
        val f = runsFile(context)
        val line = JSONObject().put("date", System.currentTimeMillis() / 1000).put("proton", proton)
            .put("container", container).put("long", long).put("device", run.device).put("run", run.toJson()).toString()
        f.appendText(line + "\n")
        val lines = f.readLines()
        if (lines.size > RUNS_MAX) f.writeText(lines.takeLast(RUNS_MAX).joinToString("\n", postfix = "\n"))
    }

    fun runLog(context: Context): List<LoggedRun> = runCatching {
        runsFile(context).readLines().mapNotNull { l ->
            runCatching {
                val o = JSONObject(l)
                LoggedRun(o.optLong("date"), o.optString("proton"), o.optString("container"), o.optBoolean("long"), o.optString("device"),
                    RunResult.from(o.getJSONObject("run")))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun clearRunLog(context: Context) { runsFile(context).delete() }

    private fun historyFile(context: Context) = File(dir(context), "history.json")

    fun exportHistory(context: Context): String = JSONObject()
        .put("format", "yurnlator-bench-history")
        .put("version", 1)
        .put("entries", JSONArray().apply { history(context).forEach { put(it.toJson()) } })
        .toString(2)

    /** Imports only benchmark summaries; the receiving device's existing history is retained. */
    fun importHistory(context: Context, json: String): Int = runCatching {
        val root = JSONObject(json)
        if (root.optString("format") != "yurnlator-bench-history" || root.optInt("version") != 1) return 0
        val array = root.optJSONArray("entries") ?: return 0
        val imported = (0 until array.length()).mapNotNull { index ->
            runCatching { HistoryEntry.from(array.getJSONObject(index)) }.getOrNull()
        }
        if (imported.isEmpty()) return 0
        val existing = history(context)
        val existingKeys = existing.mapTo(HashSet<String>()) { it.comparisonKey }
        val added = imported.distinctBy { it.comparisonKey }.filter { existingKeys.add(it.comparisonKey) }
        val merged = (added + existing).distinctBy { it.comparisonKey }.sortedByDescending { it.date }.take(100)
        historyFile(context).writeText(JSONArray().apply { merged.forEach { put(it.toJson()) } }.toString())
        added.size
    }.getOrDefault(0)

    fun history(context: Context): List<HistoryEntry> = runCatching {
        val a = JSONArray(historyFile(context).readText())
        (0 until a.length()).map { HistoryEntry.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun clearHistory(context: Context) { historyFile(context).delete() }

    /** A finished series: its best bundle per API and repeat count goes to the history. */
    private fun recordHistory(context: Context, s: BenchState) {
        val container = ContainerManager(context).getContainerById(s.containerId)
        val now = System.currentTimeMillis() / 1000
        val entries = aggregate(s.results).filter { it.ok.isNotEmpty() }.groupBy { Triple(it.combo.api, it.combo.sceneVersion, it.combo.sceneRepeats) }.values.mapNotNull { list ->
            val best = list.first()
            val run = best.ok.maxByOrNull { it.score } ?: return@mapNotNull null
            HistoryEntry(now, best.combo.api, best.combo.label, best.score, best.spreadPercent, best.ok.size, s.long,
                container?.getWineVersion().orEmpty(), container?.name.orEmpty(), run.gpuPower, run.mix.avg,
                list.size, run.device, run.resolution)
        }
        if (entries.isEmpty()) return
        val all = (entries + history(context)).take(100)
        writeJson(historyFile(context), JSONArray().apply { all.forEach { put(it.toJson()) } }.toString())
    }

    /** Top [n] working bundles per API of [s], as a confirmation series: each [repeats] times, long phases. */
    fun confirmation(s: BenchState, n: Int = 3, repeats: Int = 3): List<Combo> {
        // A game: every working bundle of the series again (runs are as long as before).
        val candidates = aggregate(s.results).filter { it.ok.isNotEmpty() }
        val top = if (s.game != null) candidates.map { it.combo } else {
            candidates.filter { it.combo.sceneVersion == Combo.SCENE_VERSION }
                .groupBy { it.combo.api }.values.flatMap { it.take(n) }.map { it.combo }
        }
        // Rounds, not one bundle three times in a row: warming up over the series favours no one.
        return (0 until repeats).flatMap { top }
    }

    /** Makes [combo] the container's own settings. */
    fun apply(context: Context, containerId: Int, combo: Combo): Boolean {
        val c = ContainerManager(context).getContainerById(containerId) ?: return false
        c.setGraphicsDriverConfig(writeConfig(c.getGraphicsDriverConfig(), "version", combo.driverId, ';').let {
            if (combo.wrapper.isNotEmpty()) writeConfig(it, "wrapper", combo.wrapper, ';') else it
        })
        if (!c.getDXWrapper().contains("dxvk")) c.setDXWrapper("dxvk+vkd3d")
        c.setDXWrapperConfig(writeConfig(c.getDXWrapperConfig(), "version", combo.dxvk, ',').let {
            if (combo.dx12) writeConfig(it, "vkd3dVersion", combo.vkd3d, ',') else it
        })
        if (combo.fexPreset.isNotEmpty()) c.setFEXCorePreset(combo.fexPreset)
        if (combo.boxPreset.isNotEmpty()) c.setBox64Preset(combo.boxPreset)
        if (combo.crossPreset.isNotEmpty()) c.cross86Preset = combo.crossPreset
        c.setEmulator(combo.emulatorSelection())
        when (combo.emulator) {
            "FEXCore" -> c.setFEXCoreVersion(combo.emulatorVersion)
            "Box64" -> c.setBox64Version(combo.emulatorVersion)
        }
        c.saveData()
        return true
    }
}
