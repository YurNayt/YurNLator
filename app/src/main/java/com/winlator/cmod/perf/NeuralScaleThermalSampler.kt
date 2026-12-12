package com.winlator.cmod.perf

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.AtomicFile
import com.winlator.cmod.core.Fsr4NpuManager
import com.winlator.cmod.xenvironment.ImageFs

/** Publishes unprivileged thermal readings for NeuralScale's automatic Vulkan backend. */
internal class NeuralScaleThermalSampler(context: Context, imageFs: ImageFs) {
    private val appContext = context.applicationContext
    private val file = AtomicFile(Fsr4NpuManager.getThermalFile(imageFs))

    fun publish(fps: Int) {
        val headroom = if (fps > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { appContext.getSystemService(PowerManager::class.java)?.getThermalHeadroom(10) }
                .getOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: -1f
        } else -1f
        val temperature = if (fps > 0) {
            runCatching {
                appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
                    ?.takeIf { it > 0 }?.div(10f)
            }.getOrNull() ?: 0f
        } else 0f
        val stream = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            stream.write("$fps $headroom $temperature\n".toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (_: Exception) {
            file.failWrite(stream)
        }
    }

    fun clear() = file.delete()
}
