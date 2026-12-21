package com.winlator.cmod.ydc

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.winlator.cmod.core.DownloadTracker
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import java.text.DateFormat
import java.util.Date

@Composable
internal fun YdcDialog(model: YdcModel, chooseVulkan: () -> Unit) {
    val selected = model.selected
    val close = { model.visible = false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(uiStr(R.string.ydc_title)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected == null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(model.page == YdcPage.LOGS, { model.browse(YdcPage.LOGS) },
                            { Text(uiStr(R.string.ydc_logs)) }, enabled = !model.busy)
                        FilterChip(model.history, { model.browse(YdcPage.REPORTS) },
                            { Text(uiStr(R.string.ydc_reports)) }, enabled = !model.busy)
                        FilterChip(model.page == YdcPage.MODULES, { model.browse(YdcPage.MODULES) },
                            { Text(uiStr(R.string.ydc_modules)) }, enabled = !model.busy)
                    }
                } else {
                    Text(selected, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                }
                when {
                    model.downloading -> DownloadControls()
                    model.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    selected != null && model.summary.isNotEmpty() -> {
                        SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            Text(model.summary)
                        }
                    }
                    model.page == YdcPage.MODULES && selected == null -> ModuleList(model, chooseVulkan)
                    model.error.isNotEmpty() -> Unit
                    model.entries.isEmpty() -> Text(uiStr(if (model.history) R.string.ydc_no_reports else R.string.ydc_no_logs))
                    else -> {
                        val context = LocalContext.current
                        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(model.entries, key = { it.file.path }) { entry ->
                                Column(Modifier.fillMaxWidth().clickable { model.read(entry.file) }.padding(vertical = 10.dp)) {
                                    Text(entry.file.name, style = MaterialTheme.typography.titleSmall)
                                    Text(date.format(Date(entry.modified)) + " · " +
                                        Formatter.formatShortFileSize(context, entry.size),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (model.error.isNotEmpty()) Text(model.error, color = MaterialTheme.colorScheme.error, maxLines = 5)
            }
        },
        dismissButton = {
            if (selected != null && !model.history && model.summary.isNotEmpty()) {
                TextButton(onClick = model::save, enabled = !model.busy && !model.saved) {
                    Text(uiStr(if (model.saved) R.string.ydc_saved else R.string.ydc_save))
                }
            }
        },
        confirmButton = {
            if (selected != null && !model.busy) {
                TextButton(onClick = { model.browse(model.page) }) { Text(uiStr(R.string.ydc_back)) }
            } else {
                TextButton(onClick = close) { Text(uiStr(R.string.ydc_close)) }
            }
        }
    )
}

@Composable
internal fun DownloadControls() {
    val key = YdcModules.TRACK
    val state = DownloadTracker.state(key)
    val pct = state?.percent ?: -1
    if (pct < 0 || state?.installing == true) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
    if (state != null && !state.installing) {
        Row {
            TextButton(onClick = {
                if (state.paused) DownloadTracker.resume(key) else DownloadTracker.pause(key)
            }) { Text(uiStr(if (state.paused) R.string.ydc_resume else R.string.ydc_pause)) }
            TextButton(onClick = { DownloadTracker.cancel(key) }) { Text(uiStr(R.string.ydc_cancel)) }
        }
    }
}

@Composable
private fun ColumnScope.ModuleList(model: YdcModel, chooseVulkan: () -> Unit) {
    val context = LocalContext.current
    var importing by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pack = model.packs.find { it.id == importing }
        importing = null
        if (uri != null && pack != null) model.install(pack, uri)
    }
    var removing by remember { mutableStateOf<YdcPack?>(null) }
    removing?.let { pack ->
        AlertDialog(onDismissRequest = { removing = null },
            text = { Text(uiStr(R.string.ydc_confirm, pack.title)) },
            confirmButton = {
                TextButton(onClick = { removing = null; model.remove(pack) }) { Text(uiStr(R.string.ydc_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(uiStr(R.string.ydc_cancel)) } })
    }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        item {
            Text(uiStr(R.string.ydc_hardware), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = chooseVulkan) { Text("YDC Vulkan · Wine →") }
            HorizontalDivider()
            Text(uiStr(R.string.ydc_self), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            Text(uiStr(R.string.ydc_info), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = model::refresh) { Text(uiStr(R.string.ydc_refresh)) }
            if (model.checked) Text(uiStr(R.string.ydc_checked), style = MaterialTheme.typography.bodySmall)
        }
        items(model.packs, key = { it.id }) { pack ->
            HorizontalDivider()
            Text(pack.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            val info = "v${pack.version} · " + Formatter.formatShortFileSize(context, pack.size)
            Text(if (pack.installed == 0) info else uiStr(R.string.ydc_installed, pack.installed) +
                if (pack.installed < pack.version) " → $info" else " · " + Formatter.formatShortFileSize(context, pack.size),
                style = MaterialTheme.typography.bodySmall)
            if (pack.installed < pack.version) {
                Row {
                    TextButton(onClick = { model.install(pack) }) {
                        Text(uiStr(if (pack.installed == 0) R.string.ydc_download else R.string.ydc_update))
                    }
                    TextButton(onClick = {
                        importing = pack.id
                        picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    }) { Text(uiStr(R.string.ydc_local)) }
                }
            }
            if (pack.installed > 0) {
                Row {
                    TextButton(onClick = { model.run(pack) }) { Text(uiStr(R.string.ydc_run)) }
                    TextButton(onClick = { removing = pack }) { Text(uiStr(R.string.ydc_remove)) }
                }
            }
        }
    }
}
