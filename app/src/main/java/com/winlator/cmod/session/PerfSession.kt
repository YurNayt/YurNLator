package com.winlator.cmod.session

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.Fsr4NpuManager
import com.winlator.cmod.core.ProcessHelper
import com.winlator.cmod.core.RootThermalBalancer
import com.winlator.cmod.core.RootThermalManager
import com.winlator.cmod.perf.CpuTopology
import com.winlator.cmod.perf.FreqTuner
import com.winlator.cmod.perf.GameModeSignal
import com.winlator.cmod.perf.NeuralScaleThermalSampler
import com.winlator.cmod.perf.PerfGpuTurbo
import com.winlator.cmod.perf.PerfPriority
import com.winlator.cmod.perf.PerfRevertRegistry
import com.winlator.cmod.perf.PerfRootApplier
import com.winlator.cmod.perf.PerformanceSettings
import com.winlator.cmod.perf.RootManager
import com.winlator.cmod.perf.TempWatchdog
import com.winlator.cmod.perf.galaxy.GalaxyPerfManager
import com.winlator.cmod.winhandler.OnGetProcessInfoListener
import com.winlator.cmod.winhandler.ProcessInfo
import com.winlator.cmod.winhandler.WinHandler
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent
import com.winlator.cmod.xenvironment.ImageFs
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The game's performance controls (ported from Bannerlator's Performance panel): Sustained
 * Performance Mode, thread priority boost, big cores, the GPU max-clock pin (KGSL turbo without
 * root on Adreno, sysfs with root) and, with root, the CPU governor / clock lock / all cores online
 * and fan max. Everything changed is put back when the game closes (and, after a crash, at the next
 * start). No "disable thermal throttling": that one is left to whoever wants it.
 *
 * Each switch: the game's own choice (a shortcut extra, kept only when it differs from the default)
 * or else the global default (Settings). Power profiles set several at once.
 */
class PerfSession(
    private val activity: Activity,
    private val container: Container?,
    private val shortcut: Shortcut?,
    private val cpuAffinity: () -> CpuAffinity,
    private val winHandler: () -> WinHandler?,
) {
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "PerfSession").apply { isDaemon = true } }
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var started = false
    @Volatile private var gameplayVisible = true
    @Volatile private var frameLimit = FpsLimit.saved(container, shortcut)
    private var thermalSampler: NeuralScaleThermalSampler? = null
    private var thermalSampling: ScheduledFuture<*>? = null
    private val rootThermalLock = Any()
    @Volatile private var rootThermal: RootThermalBalancer? = null
    private var rootThermalTripped = false

    val neuralScaleAvailable: Boolean get() = PerfGpuTurbo.isSupported

    fun neuralScaleConfig(): RootThermalManager.Config = RootThermalManager.resolveConfig(activity, container, shortcut)

    fun setNeuralScaleConfig(config: RootThermalManager.Config) {
        if (!neuralScaleAvailable || (config.isEnabled && !RootManager.isGranted)) return
        val values = mapOf(
            RootThermalManager.EXTRA_MODE to config.mode,
            RootThermalManager.EXTRA_ANTI_STICKY to if (config.antiSticky) "1" else "0",
            RootThermalManager.EXTRA_WALT_PRIME to if (config.waltPrime) "1" else "0",
            RootThermalManager.EXTRA_BYPASS_CHG to if (config.bypassCharging) "1" else "0",
            RootThermalManager.EXTRA_CPU_TARGET to config.manualCpuTargetC.toString(),
            RootThermalManager.EXTRA_BATT_TARGET to config.manualBattTargetC.toString(),
        )
        if (shortcut != null) {
            values.forEach { (key, value) -> shortcut.putExtra(key, value) }
            shortcut.saveData()
        } else if (container != null) {
            values.forEach { (key, value) -> container.putExtra(key, value) }
            container.saveData()
        } else return
        if (!started) return
        val effective = PerfRootApplier.ROOT_KEYS.associateWith { value(it) }
        io.execute {
            synchronized(rootThermalLock) { rootThermalTripped = false }
            if (rootThermal != null && useRootThermal(config)) updateRootThermal(config)
            else applyClockSettings(effective, freqProfile(), config)
        }
    }

    fun neuralScaleStatus(): RootThermalBalancer.LiveStatus? = rootThermal?.status

    fun setFrameLimit(fps: Int) {
        frameLimit = fps
    }

    @Synchronized
    fun setGameplayVisible(visible: Boolean) {
        if (gameplayVisible == visible) return
        gameplayVisible = visible
        if (!started || !neuralScaleAvailable) return
        val config = neuralScaleConfig()
        io.execute {
            if (visible && gameplayVisible) {
                startThermalSampling()
                updateRootThermal(config)
            } else if (!gameplayVisible) {
                stopThermalSampling()
                stopRootThermal()
            }
        }
    }

    private fun startThermalSampling() {
        if (thermalSampling != null || !neuralScaleAvailable || !gameplayVisible) return
        if (Fsr4NpuManager.resolveMode(container, shortcut) == Fsr4NpuManager.MODE_OFF) return
        val imageFs = ImageFs.find(activity)
        val sampler = NeuralScaleThermalSampler(activity, imageFs)
        thermalSampler = sampler
        thermalSampling = io.scheduleWithFixedDelay({
            val auto = Fsr4NpuManager.readLiveEngine(imageFs, Fsr4NpuManager.resolveEngine(container, shortcut))
                == Fsr4NpuManager.BACKEND_AUTO
            sampler.publish(if (gameplayVisible && auto) frameLimit else 0)
        }, 0, 12, TimeUnit.SECONDS)
    }

    private fun stopThermalSampling() {
        thermalSampling?.cancel(false)
        thermalSampling = null
        thermalSampler?.clear()
        thermalSampler = null
    }

    private fun stopRootThermal() = synchronized(rootThermalLock) {
        rootThermal?.stop()
        rootThermal = null
    }

    private fun updateRootThermal(config: RootThermalManager.Config) {
        synchronized(rootThermalLock) {
            if (rootThermalTripped || !started || !gameplayVisible || !useRootThermal(config)) return
            val running = rootThermal
            if (running != null) {
                running.updateConfig(config)
                return
            }
            val balancer = RootThermalBalancer(activity)
            if (container != null && Fsr4NpuManager.resolveMode(container, shortcut) != Fsr4NpuManager.MODE_OFF) {
                val imageFs = ImageFs.find(activity)
                balancer.setTelemetrySupplier {
                    val fs = Fsr4NpuManager.readLiveStatus(activity, imageFs, container, shortcut)
                    RootThermalBalancer.GameTelemetry(0f, fs.npuActive, fs.backendTag, fs.npuSync,
                        fs.htpUs / 1000f, fs.gpuUs / 1000f, fs.dispatches, fs.renderRes, fs.outputRes)
                }
            }
            rootThermal = balancer
            balancer.start(config)
        }
    }

    private fun useRootThermal(config: RootThermalManager.Config) =
        neuralScaleAvailable && RootManager.isGranted && config.isEnabled

    private fun applyClockSettings(effective: Map<String, Boolean>, freq: FreqTuner.Profile,
                                   config: RootThermalManager.Config, clearExisting: Boolean = true) {
        stopRootThermal()
        val useNeuralScale = useRootThermal(config)
        if (clearExisting || useNeuralScale) FreqTuner.clear()
        if (useNeuralScale) {
            PerfRootApplier.applyEffective(effective + dedicatedClockKeys.associateWith { false })
            updateRootThermal(config)
        } else {
            PerfRootApplier.applyEffective(effective)
            if (com.winlator.cmod.BuildConfig.DEV_FEATURES && !freq.isEmpty && RootManager.isGranted) FreqTuner.apply(freq)
        }
    }

    // ---- what each switch is -------------------------------------------------------------------

    fun value(key: String): Boolean {
        val own = shortcut?.getExtra(key, "") ?: ""
        if (own == "1" || own == "0") return own == "1"
        return PerformanceSettings.globalDefault(key)
    }

    /** The game's own setting differs from the default (shown as "this game"). */
    fun isOwn(key: String): Boolean = (shortcut?.getExtra(key, "") ?: "").let { it == "1" || it == "0" }

    fun set(key: String, on: Boolean) {
        if (shortcut != null) {
            shortcut.putExtra(key, if (on == PerformanceSettings.globalDefault(key)) null else if (on) "1" else "0")
            shortcut.saveData()
        } else {
            PerformanceSettings.setGlobalDefault(key, on)
        }
        applyLive(key, on)
    }

    /** Back to the defaults for every switch of this game. */
    fun resetToDefaults() {
        for (key in KEYS) {
            if (shortcut != null && isOwn(key)) shortcut.putExtra(key, null)
            applyLive(key, PerformanceSettings.globalDefault(key))
        }
        shortcut?.saveData()
        if (!freqProfile().isEmpty) setFreqProfile(FreqTuner.Profile())
    }

    // ---- own CPU / GPU clocks (root) ------------------------------------------------------------

    /** This game's own frequency limits (saved with the shortcut; for this session only without one). */
    fun freqProfile(): FreqTuner.Profile =
        if (shortcut != null) FreqTuner.Profile.decode(shortcut.getExtra(FREQ_PROFILE, "")) else sessionFreq

    private var sessionFreq = FreqTuner.Profile()

    fun setFreqProfile(p: FreqTuner.Profile) {
        if (shortcut != null) {
            shortcut.putExtra(FREQ_PROFILE, p.encode().ifEmpty { null })
            shortcut.saveData()
        } else sessionFreq = p
        if (!started) return
        val effective = PerfRootApplier.ROOT_KEYS.associateWith { value(it) }
        io.execute {
            runCatching {
                // The switches ("CPU at max clock", "GPU at max clock") share these nodes: put the
                // tuner's back, let the switches set theirs again, then the limits go on top.
                applyClockSettings(effective, p, neuralScaleConfig())
            }
        }
    }

    // ---- profiles --------------------------------------------------------------------------------

    fun applyProfile(name: String) {
        val perf = name == PROFILE_PERFORMANCE
        val balanced = name == PROFILE_BALANCED
        set(SUSTAINED, perf || balanced)
        set(PRIORITY, perf)
        set(BIG_CORES, perf)
        set(PerfRootApplier.KEY_GPU_CLOCK_LOCK, perf)
        if (RootManager.isGranted) {
            set(PerfRootApplier.KEY_CPU_GOVERNOR, perf)
            set(PerfRootApplier.KEY_CPU_FREQ_LOCK, perf)
            set(PerfRootApplier.KEY_CORES_ONLINE, perf)
        }
    }

    /** Which profile the switches match ("" = a custom mix). */
    fun currentProfile(): String {
        val s = value(SUSTAINED); val p = value(PRIORITY); val b = value(BIG_CORES); val g = value(PerfRootApplier.KEY_GPU_CLOCK_LOCK)
        val rootOn = RootManager.isGranted && (value(PerfRootApplier.KEY_CPU_GOVERNOR) || value(PerfRootApplier.KEY_CPU_FREQ_LOCK) || value(PerfRootApplier.KEY_CORES_ONLINE))
        val rootAll = !RootManager.isGranted || (value(PerfRootApplier.KEY_CPU_GOVERNOR) && value(PerfRootApplier.KEY_CPU_FREQ_LOCK) && value(PerfRootApplier.KEY_CORES_ONLINE))
        return when {
            !s && !p && !b && !g && !rootOn -> PROFILE_STOCK
            s && !p && !b && !g && !rootOn -> PROFILE_BALANCED
            s && p && b && g && rootAll -> PROFILE_PERFORMANCE
            else -> ""
        }
    }

    // ---- session ---------------------------------------------------------------------------------

    /** Before the game starts: big cores go into the affinity the windows get. */
    fun prepareLaunch() {
        if (value(BIG_CORES)) bigCoreMask()?.let { cpuAffinity().setPreferredMask(it) }
    }

    /** The game screen is up. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        // The environment starts on a worker thread: window changes made from there broke the
        // views later shown or hidden (the HUD and the on-screen controls stayed invisible).
        val sustained = value(SUSTAINED)
        ui.post { runCatching { activity.window.setSustainedPerformanceMode(sustained) } }
        val effective = PerfRootApplier.ROOT_KEYS.associateWith { value(it) }
        io.execute {
            // A remembered root grant comes back without a prompt (the root manager answers it).
            if (!RootManager.isGranted) runCatching { RootManager.probe() }
            runCatching { applyClockSettings(effective, freqProfile(), neuralScaleConfig(), clearExisting = false) }
            runCatching { startThermalSampling() }
        }
        TempWatchdog.start(activity) {
            synchronized(rootThermalLock) {
                rootThermalTripped = true
                stopRootThermal()
            }
        }
        if (value(PRIORITY)) ui.postDelayed({ io.execute { PerfPriority.boost(GuestProgramLauncherComponent.getPid()) } }, 5000)
        container?.let { GalaxyPerfManager.start(it.rootDir) }
        GameModeSignal.enterGameplay(activity)
    }

    /** The game closes: everything changed goes back. */
    @Synchronized
    fun stop() {
        if (!started) return
        started = false
        ui.removeCallbacksAndMessages(null)
        // Activity.onDestroy runs on the main thread. RootShell.exec() can wait for a
        // blocked/slow su process, so none of the device-global cleanup may run here.
        TempWatchdog.stop()
        GameModeSignal.exitGameplay(activity)
        io.execute {
            runCatching { stopThermalSampling() }
            runCatching { stopRootThermal() }
            runCatching { PerfPriority.restore() }
            runCatching { FreqTuner.stopGuard() }
            runCatching { PerfRevertRegistry.revertAll() }
            runCatching { PerfGpuTurbo.revert() }
            runCatching { GalaxyPerfManager.stop() }
        }
        io.shutdown()
    }

    private fun applyLive(key: String, on: Boolean) {
        when (key) {
            SUSTAINED -> ui.post { runCatching { activity.window.setSustainedPerformanceMode(on) } }
            PRIORITY -> io.execute {
                if (on) PerfPriority.boost(GuestProgramLauncherComponent.getPid()) else PerfPriority.restore()
            }
            BIG_CORES -> applyBigCores(on)
            else -> io.execute {
                if (key !in dedicatedClockKeys || !useRootThermal(neuralScaleConfig())) {
                    runCatching { PerfRootApplier.apply(key, on) }
                }
            }
        }
    }

    // ---- big cores -------------------------------------------------------------------------------

    private fun bigCoreMask(): Int? {
        val list = CpuTopology.detectBigCoreCpuList()
        if (list.isEmpty()) return null
        Log.i(TAG, "prefer big cores: " + CpuTopology.describeBigCores())
        val mask = ProcessHelper.getAffinityMask(list)
        return if (mask != 0) mask else null
    }

    /** New windows get the big cores (or the launch's cores again), and running processes move now. */
    private fun applyBigCores(on: Boolean) {
        val affinity = cpuAffinity()
        val mask = if (on) bigCoreMask() ?: return else 0
        affinity.setPreferredMask(mask)
        val wh = winHandler() ?: return
        // One listing of the game's processes, then each one is pinned (the task manager's choice stays).
        wh.setOnGetProcessInfoListener(object : OnGetProcessInfoListener {
            override fun onGetProcessInfo(index: Int, count: Int, info: ProcessInfo?) {
                if (info != null) affinity.repin(info.pid, info.wow64Process, wh)
                if (count == 0 || index >= count - 1) wh.setOnGetProcessInfoListener(null)
            }
        })
        wh.listProcesses()
    }

    companion object {
        private const val TAG = "PerfSession"
        const val SUSTAINED = "sustainedPerfMode"
        const val PRIORITY = "perfPriorityBoost"
        const val BIG_CORES = "preferBigCores"
        /** Shortcut extra: [FreqTuner.Profile.encode]. */
        const val FREQ_PROFILE = "freqProfile"
        val KEYS = listOf(SUSTAINED, PRIORITY, BIG_CORES) + PerfRootApplier.ROOT_KEYS
        private val dedicatedClockKeys = setOf(
            PerfRootApplier.KEY_CPU_GOVERNOR, PerfRootApplier.KEY_CPU_FREQ_LOCK, PerfRootApplier.KEY_GPU_CLOCK_LOCK,
        )

        const val PROFILE_STOCK = "stock"
        const val PROFILE_BALANCED = "balanced"
        const val PROFILE_PERFORMANCE = "performance"
    }
}
