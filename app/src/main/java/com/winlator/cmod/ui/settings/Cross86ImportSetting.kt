package com.winlator.cmod.ui.settings

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.Cross86Import
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun Cross86VersionSetting(revision: String, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf(Cross86Runtime.revisions(context)) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty() || busy) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val names = uris.map { uri ->
                        if (uris.size == 1) "" else resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                            ?: throw IOException("Missing file name")
                    }
                    val sources = uris.map { uri ->
                        Cross86Import.Source { resolver.openInputStream(uri) ?: throw IOException("Unreadable file") }
                    }
                    Cross86Import.install(Cross86Runtime.importRoot(context), names, sources)
                }
                versions = Cross86Runtime.revisions(context)
                onSelect(id)
                Toast.makeText(context, uiStr(R.string.cross86_import_done, id), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Cross86", "Import failed", e)
                Toast.makeText(context, uiStr(R.string.cross86_import_failed), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    SettingChoice(uiStr(R.string.l_cross86_version), revision, versions) { onSelect(it) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.FileUpload, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiStr(R.string.cross86_import))
        }
        Text(uiStr(R.string.cross86_import_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
