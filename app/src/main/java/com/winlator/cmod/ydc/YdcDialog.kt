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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import java.text.DateFormat
import java.util.Date

@Composable
internal fun YdcDialog(model: YdcModel) {
    val selected = model.selected
    val close = { model.visible = false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(uiStr(R.string.ydc_title)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!model.history, { model.browse(false) },
                            { Text(uiStr(R.string.ydc_logs)) }, enabled = !model.busy)
                        FilterChip(model.history, { model.browse(true) },
                            { Text(uiStr(R.string.ydc_reports)) }, enabled = !model.busy)
                    }
                } else {
                    Text(selected.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                }
                when {
                    model.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    selected != null && model.summary.isNotEmpty() -> {
                        SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            Text(model.summary)
                        }
                    }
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
                TextButton(onClick = { model.browse(model.history) }) { Text(uiStr(R.string.ydc_back)) }
            } else {
                TextButton(onClick = close) { Text(uiStr(R.string.ydc_close)) }
            }
        }
    )
}
