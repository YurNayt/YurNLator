package com.winlator.cmod.ydc

import android.app.Application
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.winlator.cmod.R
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

class YdcModel(app: Application) : AndroidViewModel(app) {
    private val reports = File(app.filesDir, "ydc/reports")
    var visible by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var history by mutableStateOf(false)
        private set
    var entries by mutableStateOf(emptyList<YdcEntry>())
        private set
    var selected by mutableStateOf<File?>(null)
        private set
    var summary by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var saved by mutableStateOf(false)
        private set

    fun open() {
        visible = true
        if (!busy && selected == null) browse(history)
    }

    fun browse(savedReports: Boolean) {
        if (busy) return
        selected = null
        history = savedReports
        entries = emptyList()
        summary = ""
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
        selected = file
        saved = history
        summary = ""
        runTask({
            if (!file.isFile || Files.isSymbolicLink(file.toPath())) throw IOException(file.name)
            if (history) file.readText() else pythonLock.withLock {
                // Initialization and analysis stay off the UI thread, even on first launch.
                if (!Python.isStarted()) Python.start(AndroidPlatform(getApplication<Application>()))
                Python.getInstance().getModule("ydc_android")
                    .callAttr("diagnose", file.absolutePath).toString()
            }
        }) { summary = it }
    }

    fun save() {
        val file = selected ?: return
        if (busy || saved || summary.isEmpty()) return
        val content = file.name + "\n\n" + summary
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

    private fun <T> runTask(work: suspend () -> T, done: (T) -> Unit) {
        error = ""
        busy = true
        viewModelScope.launch {
            try {
                done(withContext(Dispatchers.IO) { work() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = uiStr(R.string.ydc_error, e.message ?: e.javaClass.simpleName)
            } catch (e: LinkageError) {
                error = uiStr(R.string.ydc_error, e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        val pythonLock = Mutex()
        val REPORT = Regex("YDC-[0-9]+[.]txt")
    }
}
