package com.winlator.cmod.ui.components

import android.app.Activity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

internal object CrashReportDialog {
    fun show(activity: Activity, report: String, saved: String?, outOfMemory: Boolean,
             onShare: () -> Unit, onCopy: () -> Unit) {
        val window = ComponentDialog(activity)
        window.showEdgeToEdge(transparentBackground = true) {
            var showReport by rememberSaveable { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = window::dismiss,
                icon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
                title = {
                    Text(uiStr(if (outOfMemory) R.string.yurn_crash_memory
                        else R.string.l_crash_yurnlator_closed_unexpectedly_last_time))
                },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (saved != null) Text(uiStr(R.string.l_crash_saved_1_s, saved).trim())
                        TextButton(onClick = { showReport = !showReport }) {
                            Text(uiStr(if (showReport) R.string.yurn_crash_hide_report else R.string.yurn_crash_show_report))
                        }
                        if (showReport) SelectionContainer {
                            Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = window::dismiss) { Text(uiStr(R.string.l_qm_close)) }
                    TextButton(onClick = onCopy) { Text(uiStr(R.string.l_fm_copy)) }
                },
                confirmButton = {
                    TextButton(onClick = onShare) { Text(uiStr(R.string.l_crash_share)) }
                }
            )
        }
    }
}
