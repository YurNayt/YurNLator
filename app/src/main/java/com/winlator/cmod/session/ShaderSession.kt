package com.winlator.cmod.session

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.EnvVars
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

/** Shares the game's final Vulkan environment, never the Android UI's Vulkan device. */
class ShaderSession private constructor(
    private val context: Context, private val game: File, private val options: ShaderOptions,
    private val driver: String, private val identity: String, private val events: File?
) {
    private val tools = File(context.filesDir, "shader-tools")
    private val profile = File(game, ShaderStore.key(Build.FINGERPRINT, identity))
    private val inputs = File(profile, "runs")
    private val pending = File(profile, "pending")
    private val lost = File(profile, "lost")
    private val cache = File(profile, "ready.vkpc")
    private val mesa = File(profile, "mesa")
    private val stamp = File(profile, "stamp")
    @Volatile var abortLaunch = false
        private set
    private val hold = File(profile, "hold")
    fun diagnosticsEnabled() = events != null
    private val replayLog = events?.let { File(it.parentFile, it.name.removeSuffix(".shaders.log") + ".replay.log") }
    private val request = File(game, "request")
    private val variables = linkedMapOf<String,String>()
    private lateinit var root: File
    @Volatile private var failed = false
    @Volatile private var cancelled = false
    @Volatile private var active = false
    @Volatile private var process: Process? = null

    @Volatile var progress: Consumer<String>? = null
    fun detachUi() {
        progress = null
        if (!active && background?.isAlive != true) {
            stop()
            synchronized(lock) { if (owner === this) owner = null }
        }
    }

    private fun status(text: String) {
        progress?.accept(text)
        ShaderStore.store(File(game, "status"), driver + "\n" + text)
    }

    private fun install() {
        tools.mkdirs()
        for (name in listOf("libYurnCapture.so", "yurn-replay")) {
            val tmp = File.createTempFile("guest", ".bin", tools)
            try {
                context.assets.open("shaders/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                check(tmp.setExecutable(true, true) && tmp.renameTo(File(tools, name)))
            } finally { tmp.delete() }
        }
        val manifest = JSONObject().put("file_format_version", "1.0.0").put("layer", JSONObject()
            .put("name", LAYER).put("type", "GLOBAL").put("api_version", "1.4.303")
            .put("implementation_version", "1").put("description", "YurNLator Fossilize")
            .put("library_path", File(tools, "libYurnCapture.so").absolutePath)
            .put("functions", JSONObject().put("vkGetInstanceProcAddr", "VK_LAYER_fossilize_GetInstanceProcAddr")
                .put("vkGetDeviceProcAddr", "VK_LAYER_fossilize_GetDeviceProcAddr")))
        ShaderStore.store(File(tools, "yurn.json"), manifest.toString())
    }

    /** Called after True DisplayX, wrappers, overrides and logging have all been applied. */
    fun prepare(env: EnvVars, workDir: File) {
        try {
            root = workDir
            install()
            check(inputs.mkdirs() || inputs.isDirectory)
            ShaderStore.store(File(game, "last"), profile.name)
            val action = request.takeIf { it.isFile }?.readText()
            if (action == "prepare" && ShaderStore.pause(profile) == "replay_pause" && !hot()) {
                check(hold.delete())
            }
            if (action == "rebuild") {
                hold.delete()
                lost.delete()
                stamp.delete()
            }
            val pause = ShaderStore.pause(profile)
            if (pause != null) {
                record(pause, 0, 0)
                status(when (pause) {
                    "gpu_pause" -> "Пауза после потери GPU. Проверьте драйвер."
                    "legacy_pause" -> "Пауза от предыдущей версии. Причина не сохранена."
                    else -> "Пауза подготовки · ${hold.readText().take(160)}"
                })
                return
            }
            // An uncommitted capture belongs to an interrupted launch.
            ShaderStore.clear(pending)
            ShaderStore.prune(profile, options.bytes)
            check(pending.mkdirs() && (mesa.mkdirs() || mesa.isDirectory))
            for (key in env) variables[key] = env.get(key)
            if (!env.has("MESA_SHADER_CACHE_DIR")) {
                variables["MESA_SHADER_CACHE_DIR"] = mesa.path
                variables["MESA_SHADER_CACHE_MAX_SIZE"] = "${options.limit}M"
            }
            if (action != null && !hot()) request.delete()
            if (action != null || options.mode == "auto") {
                if (!replay(action != null) && (hold.exists() || lost.exists() || abortLaunch || failed)) return
            }
            if (cancelled || failed) return
            val layers = env.get("VK_INSTANCE_LAYERS").split(':').filter { it.isNotBlank() }
            val paths = env.get("VK_LAYER_PATH").split(':').filter { it.isNotBlank() }
            if (!env.has("MESA_SHADER_CACHE_DIR")) {
                env.put("MESA_SHADER_CACHE_DIR", mesa.path)
                env.put("MESA_SHADER_CACHE_MAX_SIZE", "${options.limit}M")
            }
            env.put("VK_LAYER_PATH", (paths + tools.path).distinct().joinToString(":"))
            env.put("VK_INSTANCE_LAYERS", (layers + LAYER).distinct().joinToString(":"))
            env.put("FOSSILIZE_DUMP_PATH", File(pending, "pipeline").path)
            env.put("YURN_SHADER_LOST", lost.path)
            if (cache.isFile && (options.mode != "record" || action != null)) env.put("YURN_SHADER_INPUT", cache.path)
            if (events != null) env.put("YURN_SHADER_EVENTS", events.path)
            active = true
            status("Запись Vulkan · ${options.mode}")
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            Log.w(TAG, "Shader tools unavailable", e)
        }
    }

    private fun hot(): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        return options.thermal && (power.isPowerSaveMode || (Build.VERSION.SDK_INT >= 29 &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE))
    }

    private fun record(kind: String, code: Int, elapsed: Long) {
        runCatching { events?.appendText("[YurnShader] pid=0 event=$kind id=0 count=0 result=$code ms=$elapsed\n") }
    }

    private fun unfinished(jobs: Map<String, Long>) {
        runCatching {
            for ((id, start) in jobs) events?.appendText("[YurnShader] pid=0 event=prepare id=$id count=1 result=0 ms=${SystemClock.elapsedRealtime()-start}\n")
        }
    }

    private fun replay(force: Boolean): Boolean {
        val files = ShaderStore.archives(inputs)
        if (files.isEmpty()) return true
        val current = ShaderStore.stamp(files)
        if (!force && cache.isFile && stamp.isFile && stamp.readText() == current) return true
        if (hot() || cancelled || failed || files.sumOf { it.path.length } > 90000 ||
            profile.usableSpace < 256L * 1048576) {
            status("Подготовка отложена · проверьте нагрев, питание и место")
            return false
        }
        val temp = File(profile, "build.part")
        temp.delete()
        if (!force && cache.isFile && cache.length() <= options.bytes) cache.copyTo(temp)
        val command = listOf(File(tools, "yurn-replay").path, "--num-threads", options.workers.toString(),
            "--on-disk-pipeline-cache", temp.path) + files.map { it.path }
        val builder = ProcessBuilder(command).directory(root).redirectErrorStream(true)
        builder.environment().apply {
            putAll(variables)
            for (key in keys.toList()) if (key.startsWith("FOSSILIZE") || key.startsWith("PANVK_MEM_") ||
                key.startsWith("YURN_SHADER_") || key == "VK_INSTANCE_LAYERS" || key == "LD_PRELOAD") remove(key)
            put("DISABLE_FOSSILIZE", "1")
            if (options.lowPriority) put("YURN_REPLAY_NICE", "1")
        }
        val start = SystemClock.elapsedRealtime()
        val last = AtomicLong(start)
        val running = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val count = AtomicLong()
        val errors = AtomicLong()
        val seen = AtomicLong()
        val recorded = File(profile, "recorded").takeIf { it.isFile }?.readText()?.toLongOrNull()
        status("Подготовка · ${files.size} архивов")
        val output = runCatching { replayLog?.let { java.io.FileOutputStream(it, true).bufferedWriter() } }.getOrNull()
        fun writeLog(text: String) {
            // Do not stop draining the subprocess pipe on a storage failure.
            runCatching {
                output?.write(text + "\n")
                if (!text.startsWith("YURN begin ") && !text.startsWith("YURN end ")) output?.flush()
            }
        }
        writeLog("YURN config threads=${options.workers} low=${options.lowPriority} archives=${files.size} driver=$driver")
        val proc = try {
            builder.start()
        } catch (e: java.io.IOException) {
            writeLog("Fossilize ERROR: ${e.message}")
            runCatching { output?.close() }
            record("spawn_error", -1, 0)
            ShaderStore.store(hold, "не удалось запустить Fossilize")
            status("Подготовка · не удалось запустить Fossilize")
            return false
        }
        val stage = java.util.concurrent.atomic.AtomicReference("запуск")
        process = proc
        try {
            val reader = Thread({
                runCatching {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            writeLog(line)
                            if (line.startsWith("YURN stage ")) {
                                stage.set(line.removePrefix("YURN stage ").take(48))
                            } else if (line.startsWith("YURN begin ")) {
                                stage.set("компиляция")
                                last.set(SystemClock.elapsedRealtime())
                                seen.incrementAndGet()
                                running[line.substringAfterLast(' ')] = last.get()
                            } else if (line.startsWith("YURN end ")) {
                                running.remove(line.substringAfter("YURN end ").substringBefore(' '))
                                if (line.endsWith(" 0")) count.incrementAndGet() else errors.incrementAndGet()
                                last.set(SystemClock.elapsedRealtime())
                            }
                        }
                    }
                }
                runCatching { output?.close() }
            }, "ShaderProgress").apply { isDaemon = true; start() }
            while (!proc.waitFor(1, TimeUnit.SECONDS)) {
                if (cancelled || hot() || failed) {
                    status("Подготовка приостановлена")
                    return false
                }
                val now = SystemClock.elapsedRealtime()
                if (now - last.get() > 90000 || now - start > 900000) {
                    abortLaunch = true
                    unfinished(running)
                    record("timeout", -1, now - start)
                    ShaderStore.store(hold, "тайм-аут · ${stage.get()}")
                    status("Пауза · тайм-аут подготовки · ${stage.get()}")
                    return false
                }
                status("Подготовлено ${count.get()} из ${recorded ?: seen.get()}")
            }
            reader.join(2000)
            if (cancelled || failed) return false
            val rc = proc.exitValue()
            if (rc != 0) unfinished(running)
            if (rc == 42) {
                abortLaunch = true
                lost.createNewFile()
                record("replay", -4, SystemClock.elapsedRealtime() - start)
                status("Пауза · потеря GPU при подготовке · ${stage.get()}")
                return false
            }
            record("replay", rc, SystemClock.elapsedRealtime() - start)
            if (rc != 0 || reader.isAlive || count.get() == 0L || errors.get() != 0L ||
                temp.length() !in 32L..minOf(options.bytes, 512L*1048576)) {
                val reason = when {
                    rc != 0 -> "код $rc · ${stage.get()}"
                    reader.isAlive -> "чтение журнала не завершено"
                    errors.get() != 0L -> "ошибок компиляции · ${errors.get()}"
                    count.get() == 0L -> "нет готовых пайплайнов"
                    else -> "некорректный размер кеша · ${temp.length()} байт"
                }
                if (rc == 0) record("invalid_cache", -1, 0)
                ShaderStore.store(hold, reason)
                status("Подготовка не завершена · $reason · ${count.get()} успешно")
                return false
            }
            check(temp.renameTo(cache))
            ShaderStore.store(stamp, current)
            ShaderStore.store(File(profile, "count"), count.toString())
            status("Подготовлено ${count.get()} пайплайнов")
            return true
        } finally {
            if (proc.isAlive) proc.destroyForcibly()
            process = null
            temp.delete()
        }
    }

    fun gpuFailure() {
        failed = true
        process?.destroyForcibly()
        if (options.protect) runCatching { lost.createNewFile() }
    }

    fun stop() {
        cancelled = true
        process?.destroyForcibly()
    }

    fun finish() {
        if (!active) {
            synchronized(lock) { if (owner === this && background?.isAlive != true) owner = null }
            return
        }
        active = false
        progress = null
        synchronized(lock) {
            if (owner !== this) return
            background = Thread({
                try {
                    if (lost.exists() || failed) {
                        ShaderStore.clear(pending)
                        if (options.protect) {
                            lost.createNewFile()
                            status("Пауза · потеря GPU. Новая запись исключена.")
                        } else {
                            lost.delete()
                            status("Ошибка GPU · запись исключена")
                        }
                    } else {
                        val previous = ShaderStore.index(ShaderStore.archives(inputs))
                        val fresh = ShaderStore.index(ShaderStore.archives(pending))
                        if (previous.containsAll(fresh)) ShaderStore.clear(pending)
                        else check(pending.renameTo(File(inputs, System.currentTimeMillis().toString())))
                        ShaderStore.prune(profile, options.bytes)
                        val total = ShaderStore.index(ShaderStore.archives(inputs)).size
                        ShaderStore.store(File(profile, "recorded"), total.toString())
                        status(if (total == 0) "Нет записей Vulkan" else "Записано пайплайнов · $total")
                        if (!cancelled && options.background && options.mode == "auto") {
                            replay(false)
                            ShaderStore.prune(profile, options.bytes)
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Finishing capture", e)
                    runCatching { status("Ошибка обработки кеша") }
                } finally {
                    synchronized(lock) { if (owner === this) owner = null }
                }
            }, "ShaderBackground").apply { isDaemon = true; start() }
        }
    }

    companion object {
        private const val LAYER = "VK_LAYER_fossilize"
        private const val TAG = "YurnShaders"
        private val lock = Any()
        private var owner: ShaderSession? = null
        private var background: Thread? = null

        fun gameDir(context: Context, shortcut: Shortcut) = File(context.filesDir,
            "shaders/" + ShaderStore.key(shortcut.container.id.toString(), shortcut.path.orEmpty()))

        @JvmStatic fun beforeLaunch() {
            val worker = synchronized(lock) {
                owner?.stop()
                background
            }
            worker?.join(2500)
            synchronized(lock) { if (worker?.isAlive != true) owner = null }
        }

        @JvmStatic fun create(context: Context, container: Container, shortcut: Shortcut?, driver: String,
                              identity: String, sessionLog: File?): ShaderSession? {
            if (shortcut == null) return null
            val raw = shortcut.getExtra(ShaderOptions.KEY).orEmpty().ifEmpty { container.getExtra(ShaderOptions.KEY, "") }
            val opt = ShaderOptions.parse(raw)
            if (opt.mode == "off") return null
            val events = sessionLog?.takeIf { opt.diagnostics }?.let { File(it.parentFile, it.nameWithoutExtension + ".shaders.log") }
            synchronized(lock) {
                if (owner != null) return null
                return ShaderSession(context.applicationContext, gameDir(context, shortcut), opt, driver, identity, events)
                    .also { owner = it }
            }
        }

        fun action(game: File, action: String): Boolean = synchronized(lock) {
            if (owner?.game == game) return false
            if (action == "clear") ShaderStore.clear(game)
            else ShaderStore.store(File(game, "request"), action)
            true
        }
    }
}
