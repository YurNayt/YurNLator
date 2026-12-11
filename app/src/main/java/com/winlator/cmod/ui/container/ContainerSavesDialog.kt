package com.winlator.cmod.ui.container

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.core.SaveBackup
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.ui.components.showEdgeToEdge
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat

internal object ContainerSavesDialog {
    private data class Archive(val backup: SaveBackup.Backup, val date: String, val size: String)

    private fun readArchives(container: Container): List<Archive> {
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        return SaveBackup.list(container).map {
            Archive(it, format.format(it.date), StringUtils.formatBytes(it.size))
        }
    }

    private fun Archive.details(): String {
        val reason = when (backup.reason) {
            "session" -> uiStr(R.string.l_sv_r_session)
            "proton" -> uiStr(R.string.l_sv_r_proton)
            "remove" -> uiStr(R.string.l_sv_r_remove)
            "before-restore" -> uiStr(R.string.l_sv_r_restore)
            "manual" -> uiStr(R.string.l_sv_r_manual)
            else -> null
        }
        return listOfNotNull(reason, size).joinToString(" · ")
    }

    fun show(context: Context, container: Container) {
        val window = ComponentDialog(context)
        window.showEdgeToEdge(transparentBackground = true) {
            val scope = rememberCoroutineScope()
            var archives by remember { mutableStateOf<List<Archive>?>(null) }
            var selected by remember { mutableStateOf<Archive?>(null) }
            var busy by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(container.id) {
                archives = withContext(Dispatchers.IO) { readArchives(container) }
            }

            fun runOperation(operation: suspend () -> String) {
                if (busy) return
                busy = true
                status = null
                scope.launch {
                    try {
                        status = operation()
                        archives = withContext(Dispatchers.IO) { readArchives(container) }
                    } finally {
                        busy = false
                    }
                }
            }

            val pending = selected
            val loaded = archives
            val close: () -> Unit = {
                if (!busy) {
                    if (pending == null) window.dismiss() else selected = null
                }
            }
            AlertDialog(
                onDismissRequest = close,
                title = { Text(uiStr(if (pending == null) R.string.l_sv_title else R.string.l_sv_restore_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (pending != null) {
                            Text(uiStr(R.string.l_sv_restore_msg, "${pending.date} · ${pending.details()}"))
                        } else {
                            Text(container.name, style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                            if (loaded != null && loaded.isEmpty()) {
                                Text(uiStr(R.string.l_sv_none, SaveBackup.dirFor(container).path))
                            } else if (loaded != null) {
                                LazyColumn(
                                    Modifier.heightIn(max = 280.dp).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(loaded, key = { it.backup.file.name }) { archive ->
                                        Surface(
                                            onClick = { selected = archive },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(archive.date, style = MaterialTheme.typography.titleSmall)
                                                    Text(archive.details(), style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Icon(Icons.Outlined.Restore, uiStr(R.string.l_sv_restore),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                            if (busy || loaded == null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(uiStr(R.string.l_qm_loading))
                                }
                            }
                            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = close, enabled = !busy) {
                        Text(uiStr(if (pending == null) R.string.l_qm_close else R.string.l_qm_cancel))
                    }
                },
                confirmButton = {
                    Button(enabled = !busy && loaded != null, onClick = {
                        if (pending != null) selected = null
                        runOperation {
                            if (pending == null) {
                                val result = withContext(Dispatchers.IO) {
                                    SaveBackup.backupResult(container, SaveBackup.Reason.MANUAL)
                                }
                                when (result.status) {
                                    SaveBackup.BackupStatus.CREATED ->
                                        uiStr(R.string.l_sv_saved, result.file?.parent.orEmpty())
                                    SaveBackup.BackupStatus.UNCHANGED, SaveBackup.BackupStatus.NO_FILES ->
                                        uiStr(R.string.l_sv_nothing)
                                    SaveBackup.BackupStatus.FAILED -> uiStr(R.string.yurn_backup_failed)
                                }
                            } else {
                                val count = withContext(Dispatchers.IO) {
                                    runCatching { SaveBackup.restore(container, pending.backup) }.getOrDefault(-1)
                                }
                                if (count < 0) uiStr(R.string.l_sv_restore_failed)
                                else uiStr(R.string.l_sv_restored, count)
                            }
                        }
                    }) {
                        Text(uiStr(if (pending == null) R.string.l_sv_backup_now else R.string.l_sv_restore))
                    }
                }
            )
        }
    }
}
