package com.winlator.cmod.session

import android.content.Context
import android.util.Log
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.widget.LogView
import org.json.JSONObject
import java.io.File

/** Install only for the final guest process, independently of Wine logging and Fossilize. */
object VulkanErrors {
    private const val LAYER = "VK_LAYER_YURN_errors"
    private const val LIBRARY = "libYurnErrors.so"

    @JvmStatic
    fun configure(context: Context, env: EnvVars) {
        if (env.get("YDC_VK_ERRORS") != "1") return
        runCatching {
            val dir = File(context.filesDir, "vk-error-layer")
            check(dir.mkdirs() || dir.isDirectory)
            val library = File(dir, LIBRARY)
            val temp = File.createTempFile("layer", ".tmp", dir)
            try {
                context.assets.open("shaders/$LIBRARY").use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                check(temp.setExecutable(true, true) && temp.renameTo(library))
            } finally {
                temp.delete()
            }
            val layer = JSONObject().put("name", LAYER).put("type", "GLOBAL")
                .put("api_version", "1.4.303").put("implementation_version", "1")
                .put("description", "YurNLator Vulkan error recorder")
                .put("library_path", library.absolutePath)
            ShaderStore.store(File(dir, "errors.json"), JSONObject()
                .put("file_format_version", "1.1.2").put("layer", layer).toString())
            val base = File(LogView.getLogsDirectory(context), "vk-errors-${System.currentTimeMillis()}")
            env.put("YURN_VK_ERROR_PREFIX", base.absolutePath)
            if (env.get("YDC_VK_DEEP") == "1") {
                // Keep the wrapper report separate from the Vulkan error snapshots.
                if (!env.has("WRAPPER_DIAG_FILE")) env.put("WRAPPER_DIAG_FILE", base.absolutePath + ".wrapper.txt")
                if (!env.has("WRAPPER_DIAG")) env.put("WRAPPER_DIAG", "1")
            }
            fun prepend(key: String, value: String) {
                val rest = env.get(key).split(':').filter { it.isNotEmpty() && it != value }
                env.put(key, (listOf(value) + rest).joinToString(":"))
            }
            prepend("VK_LAYER_PATH", dir.absolutePath)
            prepend("VK_INSTANCE_LAYERS", LAYER)
        }.onFailure { Log.w("VulkanErrors", "Could not install optional Vulkan layer", it) }
    }
}
