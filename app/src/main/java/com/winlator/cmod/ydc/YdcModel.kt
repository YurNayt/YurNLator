package com.winlator.cmod.ydc

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.winlator.cmod.R
import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.widget.LogView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files

data class YdcEntry(val file: File, val modified: Long, val size: Long)

enum class YdcPage { LOGS, REPORTS, MODULES }

class YdcModel(app: Application) : AndroidViewModel(app) {
    private val reports = File(app.filesDir, "ydc/reports")
    var visible by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    private val root = File(app.filesDir, "ydc/modules")
    var page by mutableStateOf(YdcPage.LOGS)
        private set
    val history get() = page == YdcPage.REPORTS
    var packs by mutableStateOf(emptyList<YdcPack>())
        private set
    var vulkanReady by mutableStateOf(false)
        private set
    var vulkanError by mutableStateOf("")
        private set

    fun checkVulkan() {
        viewModelScope.launch {
            vulkanReady = withContext(Dispatchers.IO) { YdcVulkan.installed(getApplication<Application>()) }
        }
    }

    fun changeVulkan(install: Boolean) {
        if (busy) return
        val app = getApplication<Application>()
        if (install) {
            DownloadTracker.beginComponent(app, YdcModules.TRACK, YdcVulkan.TITLE)
            downloading = true
        }
        vulkanError = ""
        runTask({
            if (install) YdcVulkan.download(app) else YdcVulkan.remove(app)
        }, vulkan = true) { vulkanReady = install }
    }

    var checked by mutableStateOf(false)
        private set
    var downloading by mutableStateOf(false)
        private set
    var entries by mutableStateOf(emptyList<YdcEntry>())
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var summary by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var saved by mutableStateOf(false)
        private set

    fun open() {
        visible = true
        if (!busy && selected == null) browse(page)
    }

    fun browse(target: YdcPage) {
        if (busy) return
        selected = null
        page = target
        val savedReports = history
        entries = emptyList()
        summary = ""
        if (target == YdcPage.MODULES) {
            modules { call("inventory") }
            return
        }
        runTask({
            val dir = if (savedReports) reports else LogView.getLogsDirectory(getApplication<Application>())
            if (savedReports && !dir.exists()) return@runTask emptyList<YdcEntry>()
            val files = dir.listFiles() ?: throw IOException(dir.path)
            files.filter { file ->
                file.isFile && !Files.isSymbolicLink(file.toPath()) &&
                    if (savedReports) file.name.matches(REPORT)
                    else file.extension.lowercase() in listOf("txt", "log") &&
                        !file.name.endsWith(".shaders.log") && !file.name.contains(".panvk-")
            }.map { YdcEntry(it, it.lastModified(), it.length()) }.sortedByDescending { it.modified }
        }) { entries = it }
    }

    fun read(file: File) {
        if (busy) return
        selected = file.name
        saved = history
        summary = ""
        runTask({
            if (!file.isFile || Files.isSymbolicLink(file.toPath())) throw IOException(file.name)
            if (history) file.readText() else python("ydc_android", "diagnose", file.absolutePath)
        }) { summary = it }
    }

    private suspend fun python(module: String, function: String, vararg args: String) = pythonLock.withLock {
        if (!Python.isStarted()) Python.start(AndroidPlatform(getApplication<Application>()))
        Python.getInstance().getModule(module).callAttr(function, *args).toString()
    }

    private suspend fun call(function: String, vararg args: String): String {
        if (!root.isDirectory && !root.mkdirs()) throw IOException(root.path)
        return python("ydc_modules", function, root.absolutePath, *args)
    }

    private fun modules(work: suspend () -> String) {
        if (busy) return
        runTask({ YdcPack.parse(work()) }) { packs = it }
    }

    fun refresh() {
        if (busy) return
        runTask({ YdcPack.parse(call("refresh", YdcModules.catalog())) }) {
            packs = it
            checked = true
        }
    }

    fun remove(pack: YdcPack) = modules { call("remove", pack.id) }

    fun install(pack: YdcPack, uri: Uri? = null) {
        if (busy) return
        val app = getApplication<Application>()
        if (uri == null) {
            DownloadTracker.beginComponent(app, YdcModules.TRACK, pack.title)
            downloading = true
        }
        modules {
            val staged = YdcModules.stage(app, root, pack, uri)
            try {
                call("install", pack.id, staged.absolutePath)
            } finally {
                staged.delete()
            }
        }
    }

    fun run(pack: YdcPack) {
        if (busy) return
        selected = pack.title
        saved = false
        summary = ""
        runTask({ call("run", pack.id) }) { summary = it }
    }

    override fun onCleared() {
        if (downloading) DownloadTracker.cancel(YdcModules.TRACK)
        super.onCleared()
    }

    fun save() {
        val file = selected ?: return
        if (busy || saved || summary.isEmpty()) return
        val content = file + "\n\n" + summary
        runTask({
            if (!reports.isDirectory && !reports.mkdirs()) throw IOException(reports.path)
            val target = AtomicFile(File(reports, "YDC-${System.currentTimeMillis()}.txt"))
            val stream = target.startWrite()
            try {
                stream.write(content.toByteArray())
                target.finishWrite(stream)
            } catch (e: IOException) {
                target.failWrite(stream)
                throw e
            }
        }) { saved = true }
    }

    private fun <T> runTask(work: suspend () -> T, vulkan: Boolean = false, done: (T) -> Unit) {
        error = ""
        checked = false
        busy = true
        viewModelScope.launch {
            try {
                done(withContext(Dispatchers.IO) { work() })
            } catch (_: DownloadTracker.CancelledException) {
                // User cancelled the transfer.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = uiStr(R.string.ydc_error, e.message ?: e.javaClass.simpleName)
            } catch (e: LinkageError) {
                error = uiStr(R.string.ydc_error, e.message ?: e.javaClass.simpleName)
            } finally {
                if (downloading) {
                    DownloadTracker.finish(YdcModules.TRACK)
                    downloading = false
                }
                if (vulkan) vulkanError = error
                busy = false
            }
        }
    }

    private companion object {
        val pythonLock = Mutex()
        val REPORT = Regex("YDC-[0-9]+[.]txt")
    }
}
