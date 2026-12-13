package com.winlator.cmod.bench

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.R
import com.winlator.cmod.core.HudSensorFeed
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

    init {
        isClickable = false
        isFocusable = false
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE
        val device = listOf(Build.MANUFACTURER, Build.MODEL).distinct().joinToString(" ")
        info.addView(text("YurnBench", true))
        info.addView(text(listOf(device, "CPU  $soc", "GPU  ${gpu.ifBlank { "—" }}", runtime)
            .filter { it.isNotBlank() }.joinToString("\n")))
        stackLabel = text(stack)
        info.addView(stackLabel)
        phaseLabel = text(uiStr(R.string.l_bench_overlay_start), true)
        metrics.addView(phaseLabel)
        values = text("")
        metrics.addView(values)

        for (panel in listOf(info, metrics)) {
            panel.setPadding(dp(10), dp(7), dp(10), dp(7))
            panel.background = GradientDrawable().apply {
                setColor(Color.argb(150, 12, 17, 22))
                cornerRadius = dp(8).toFloat()
            }
        }
        addView(info, LayoutParams(dp(192), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        addView(metrics, LayoutParams(dp(170), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            safeLeft = cutout.left
            safeRight = cutout.right
            safeTop = cutout.top
            placePanels(width)
            insets
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        placePanels(w)
    }

    private fun placePanels(width: Int) {
        if (width <= 0) return
        val available = (width - safeLeft - safeRight).coerceAtLeast(0)
        val margin = dp(12)
        for ((panel, targetWidth) in listOf(info to 200, metrics to 177)) {
            val p = panel.layoutParams as LayoutParams
            val wanted = minOf(dp(targetWidth), (available * 0.30f).roundToInt()).coerceAtLeast(1)
            if (p.width != wanted || p.leftMargin != safeLeft + margin ||
                p.rightMargin != safeRight + margin || p.topMargin != safeTop + margin) {
                p.width = wanted
                p.setMargins(safeLeft + margin, safeTop + margin, safeRight + margin, 0)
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

    fun update(sample: JSONObject, live: Telemetry.Live?, battery: Float) {
        val phase = sample.optString("phase")
        val gpu = sample.optInt("gpu_level")
        val cpu = sample.optInt("cpu_level")
        phaseLabel.text = when (phase) {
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
        val fps = sample.optDouble("fps").takeIf { it.isFinite() && it > 0 && phase in setOf("gpu", "mix") }
        values.text = listOf(
            "FPS  ${fps?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—"}",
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
