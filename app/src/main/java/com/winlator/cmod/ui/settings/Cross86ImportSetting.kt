package com.winlator.cmod.ui.settings

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.winlator.cmod.contents.LocalPackages
import com.winlator.cmod.contents.ContentFileImport
import com.winlator.cmod.core.LocalInstalls
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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
    val versions = remember(ContentFileImport.revision.intValue) { Cross86Runtime.revisions(context) }
    SettingInstallChoice(uiStr(R.string.l_cross86_version), revision,
        VersionCatalog(versions, versions.toSet()), emptySet(), Cross86Runtime.EMULATOR, {}, onSelect)
}

@Composable
internal fun rememberCross86Importer(onSelect: (String) -> Unit): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty() || busy) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    if (uris.size == 1) return@withContext LocalPackages.cross86(context, uris.single())
                    val names = uris.map { uri ->
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                            ?: throw IOException("Missing file name")
                    }
                    val sources = uris.map { uri ->
                        Cross86Import.Source { resolver.openInputStream(uri) ?: throw IOException("Unreadable file") }
                    }
                    Cross86Import.install(Cross86Runtime.importRoot(context), names, sources)
                }
                LocalInstalls.mark(context, Cross86Runtime.EMULATOR, id)
                ContentFileImport.revision.intValue++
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
    return busy to { if (!busy) picker.launch(arrayOf("*/*")) }
}
