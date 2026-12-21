package com.winlator.cmod.bench

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.R
import com.winlator.cmod.ydc.YdcWorkload
import com.winlator.cmod.core.HudSensorFeed
import com.winlator.cmod.renderer.ViewTransformation
import com.winlator.cmod.ui.uiStr
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** Android-side readout for the synthetic test. It samples independently of Windows rendering. */
class BenchOverlay(context: Context, runtime: String, stack: String, gpu: String) : FrameLayout(context) {
    private val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val metrics = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val values: TextView
    private val phaseLabel: TextView
    private val stackLabel: TextView
    private val baseStack = stack
    private var actualApi = ""
    private var actualDriver = ""
    private var safeLeft = 0
    private var safeRight = 0
    private var safeTop = 0
    private var safeBottom = 0
    private val sceneFit = ViewTransformation()
    private var sceneWidth = 0
    private var sceneHeight = 0
    private var stretch = false

    init {
        isClickable = false
        isFocusable = false
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE
        val device = listOf(Build.MANUFACTURER, Build.MODEL).distinct().joinToString(" ")
        info.addView(text("YurNBench", true))
        info.addView(text(listOf(device, "CPU  $soc", "GPU  ${gpu.ifBlank { "—" }}", runtime)
            .filter { it.isNotBlank() }.joinToString("\n")))
        stackLabel = text(stack)
        info.addView(stackLabel)
        phaseLabel = text(uiStr(R.string.l_bench_overlay_start), true)
        metrics.addView(phaseLabel)
        values = text("").apply { gravity = Gravity.RIGHT }
        phaseLabel.gravity = Gravity.RIGHT
        metrics.addView(values)

        addView(info, LayoutParams(dp(192), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        addView(metrics, LayoutParams(dp(170), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            safeLeft = cutout.left
            safeRight = cutout.right
            safeTop = cutout.top
            safeBottom = cutout.bottom
            placePanels()
            insets
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        placePanels()
    }

    fun sceneBounds(guestWidth: Int, guestHeight: Int, fillsScreen: Boolean) {
        if (sceneWidth == guestWidth && sceneHeight == guestHeight && stretch == fillsScreen) return
        sceneWidth = guestWidth
        sceneHeight = guestHeight
        stretch = fillsScreen
        placePanels()
    }

    private fun placePanels() {
        if (width <= 0 || height <= 0) return
        val fit = !stretch && sceneWidth > 0 && sceneHeight > 0
        if (fit) sceneFit.update(width, height, sceneWidth, sceneHeight)
        val sceneLeft = if (fit) sceneFit.viewOffsetX else 0
        val sceneTop = if (fit) sceneFit.viewOffsetY else 0
        val sceneRight = if (fit) width - sceneLeft - sceneFit.viewWidth else 0
        val sceneBottom = if (fit) height - sceneTop - sceneFit.viewHeight else 0
        val margin = dp(12)
        val left = maxOf(sceneLeft, safeLeft) + margin
        val right = maxOf(sceneRight, safeRight) + margin
        val top = maxOf(sceneTop, safeTop) + margin
        val bottom = maxOf(sceneBottom, safeBottom) + margin
        val available = (width - left - right).coerceAtLeast(0)
        for ((panel, targetWidth) in listOf(info to 200, metrics to 177)) {
            val p = panel.layoutParams as LayoutParams
            val wanted = minOf(dp(targetWidth), (available * 0.31f).roundToInt()).coerceAtLeast(1)
            if (p.width != wanted || p.leftMargin != left || p.rightMargin != right ||
                p.topMargin != top || p.bottomMargin != bottom) {
                p.width = wanted
                p.setMargins(left, top, right, bottom)
                panel.layoutParams = p
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun text(content: String, title: Boolean = false) = TextView(context).apply {
        text = content
        textSize = if (title) 12f else 10f
        setTextColor(if (title) Color.rgb(255, 202, 143) else Color.rgb(229, 236, 243))
        typeface = Typeface.create(Typeface.MONOSPACE, if (title) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false
        setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        maxLines = if (title) 2 else 14
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(dp(2).toFloat(), 1f)
        if (title) setPadding(0, 0, 0, dp(5))
    }

    fun graphics(api: String?, driver: String?) {
        if (!api.isNullOrBlank()) actualApi = api
        if (!driver.isNullOrBlank()) actualDriver = driver
        stackLabel.text = listOf(baseStack, actualApi, actualDriver).filter { it.isNotBlank() }.distinct().joinToString("\n")
    }

    private var diagnostic = false
    private var progressBar: android.widget.ProgressBar? = null
    private var progressLabel: TextView? = null

    fun vulkan(stop: Runnable) {
        diagnostic = true
        (info.getChildAt(0) as TextView).text = "YDC Vulkan · Wine"
        setBackgroundColor(Color.rgb(13, 19, 29))
        val center = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        progressLabel = text("Wine…", true).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            center.addView(this)
        }
        progressBar = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 30000
            isIndeterminate = true
            center.addView(this, LinearLayout.LayoutParams(dp(160), dp(12)))
        }
        addView(center, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(android.widget.Button(context).apply {
            text = uiStr(R.string.l_bench_stop)
            setOnClickListener { isEnabled = false; stop.run() }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
            .apply { bottomMargin = dp(26) })
    }

    fun update(sample: JSONObject, live: Telemetry.Live?, battery: Float) {
        val phase = sample.optString("phase")
        val gpu = sample.optInt("gpu_level")
        val cpu = sample.optInt("cpu_level")
        phaseLabel.text = if (diagnostic) {
            val mode = YdcWorkload.from(sample.optInt("mode"))
            val ms = sample.optInt("elapsedMs")
            val step = sample.optInt("step")
            val pressure = mode.pressure
            val resident = mode == YdcWorkload.TEXTURE_MEMORY
            val uploads = sample.optInt("uploads")
            progressBar?.apply {
                isIndeterminate = phase.isBlank()
                max = if (pressure) sample.optInt("option", 8192) else if (resident) 512 else 30000
                progress = if (pressure) sample.optInt("verified") * 128 else if (resident) uploads else ms
            }
            progressLabel?.text = when {
                phase.isBlank() -> "Wine…"
                pressure -> "$step / ${sample.optInt("option", 8192)} MiB"
                resident -> "BC7 · $uploads / 512"
                mode == YdcWorkload.TEXTURE && step > 0 -> "BC$step · ${ms / 1000} s"
                mode == YdcWorkload.GRAPHICS && step > 0 -> "$step △\n${ms / 1000} s"
                else -> "$phase\n${ms / 1000} / 30 s"
            }
            if (phase.isBlank()) "Vulkan" else mode.title
        } else when (phase) {
            "gpu" -> uiStr(R.string.l_bench_overlay_gpu, gpu)
            "cpu" -> uiStr(R.string.l_bench_overlay_cpu, cpu)
            "cpu-single" -> uiStr(R.string.l_bench_overlay_single)
            "mix" -> uiStr(R.string.l_bench_overlay_mixed, cpu)
            "done" -> uiStr(R.string.l_bench_overlay_done)
            else -> uiStr(R.string.l_bench_overlay_start)
        }
        val sensor = HudSensorFeed.latest
        val gpuLoad = live?.gpuLoad?.takeIf { it >= 0 } ?: sensor?.gpuLoad?.toDouble()
        val cpuLoad = live?.cpuLoad?.takeIf { it >= 0 } ?: sensor?.cpuLoad?.toDouble()
        val gpuTemp = sensor?.gpuTemp
        val cpuTemp = sensor?.cpuTemp?.takeIf { it > 0 } ?: live?.cpuTemp
        val fps = sample.optDouble("fps").takeIf { it.isFinite() && it > 0 }
        values.text = listOf(
            if (diagnostic) "GPU ×${sample.optInt("passes")}\nVulkan ${sample.optLong("bytes") / 1024} KiB\nRAM ${sample.optLong("availableMiB")} MiB free\nSwap ${sample.optString("swap", "—")}"
            else "FPS  ${fps?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—"}",
            "GPU  ${percent(gpuLoad)}  ${temp(gpuTemp)}",
            "CPU  ${percent(cpuLoad)}  ${temp(cpuTemp)}",
            "GPU  ${clocks(live?.gpuMhz, sensor?.gpuMhz)}",
            "CPU  ${clocks(live?.cpuMhz, sensor?.cpuMhz)}",
            uiStr(R.string.l_bench_overlay_battery, if (battery > 0) String.format(Locale.getDefault(), "%.1f °C", battery) else "—"),
        ).joinToString("\n")
    }

    private fun percent(value: Double?): String =
        value?.takeIf { it.isFinite() && it >= 0 }?.let { "${it.roundToInt()}%" } ?: "—"

    private fun temp(value: Int?): String = value?.takeIf { it > 0 }?.let { "$it °C" } ?: "—"

    private fun clocks(value: Double?, fallback: Int?): String =
        (fallback?.takeIf { it > 0 } ?: value?.takeIf { it.isFinite() && it > 0 }?.roundToInt())?.let { "$it MHz" } ?: "—"
}
