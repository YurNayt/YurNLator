package com.winlator.cmod.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.R
import com.winlator.cmod.core.FileManagerOperations
import com.winlator.cmod.core.TextDocument
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.theme.ThemedButton as Button
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.windowShape
import com.winlator.cmod.ui.theme.windowWallpaper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

enum class FileOperation { RENAME, DELETE, INFO, EDIT, IMAGE }

internal class FileRequest(val file: File, val operation: FileOperation, val onChanged: Runnable, val onClosed: Runnable)

@Composable
internal fun FileManagerDialog(request: FileRequest, close: () -> Unit) {
    val file = request.file
    when (request.operation) {
        FileOperation.EDIT -> TextEditor(request, close)
        FileOperation.IMAGE -> ImageViewer(file, close)
        FileOperation.INFO -> AppearanceAlertDialog(
            onDismissRequest = close,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(uiStr(R.string.fm_info)) },
            text = {
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(file.name, style = MaterialTheme.typography.titleMedium)
                        Text(file.absolutePath)
                        if (!file.isDirectory) {
                            Text(uiStr(R.string.fm_size, Formatter.formatFileSize(LocalContext.current, file.length()), file.length()))
                            val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                            Text(type ?: file.extension.uppercase().ifEmpty { "—" })
                        } else {
                            val count by produceState("…", file) {
                                value = withContext(Dispatchers.IO) { file.list()?.size?.toString() ?: "—" }
                            }
                            Text(uiStr(R.string.l_fm_folder_items_1_s, count))
                        }
                        Text(uiStr(R.string.fm_modified, DateFormat.getDateTimeInstance().format(Date(file.lastModified()))))
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(uiStr(R.string.l_qm_close)) } }
        )
        else -> ChangeFileDialog(request, close)
    }
}

@Composable
private fun ChangeFileDialog(request: FileRequest, close: () -> Unit) {
    val deleting = request.operation == FileOperation.DELETE
    val title = uiStr(if (deleting) R.string.l_set_delete else R.string.l_fm_rename)
    val file = request.file
    var name by remember { mutableStateOf(file.name) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val valid = name != file.name && FileManagerOperations.validName(name)
    fun submit() {
        busy = true
        scope.launch {
            error = withContext(Dispatchers.IO) {
                try {
                    if (deleting) FileManagerOperations.delete(file)
                    else FileManagerOperations.rename(file, name)
                    null
                } catch (_: java.nio.file.FileAlreadyExistsException) {
                    uiStr(R.string.l_fm_the_destination_1_s_already_exists, name)
                } catch (_: Exception) {
                    uiStr(if (deleting) R.string.fm_delete_failed else R.string.l_fm_rename_failed)
                }
            }
            busy = false
            if (error == null || deleting) request.onChanged.run()
            if (error == null) close()
        }
    }
    AppearanceAlertDialog(
        onDismissRequest = { if (!busy) close() },
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (deleting) Text(uiStr(R.string.l_fm_are_you_sure_you_want_to, file.name))
                else OutlinedTextField(name, { name = it; error = null }, enabled = !busy, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), isError = error != null)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(uiStr(R.string.l_qm_cancel)) } },
        confirmButton = {
            Button(onClick = ::submit, enabled = !busy && (deleting || valid), shape = CircleShape,
                colors = if (deleting) ButtonDefaults.buttonColors(containerColor = Color(0xFFBA1A1A), contentColor = Color.White)
                    else ButtonDefaults.buttonColors()) { Text(title) }
        }
    )
}

@Composable
private fun FileWindow(file: File, close: () -> Unit, actions: @Composable RowScope.() -> Unit,
                       content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepDialogFullscreen()
        Surface(Modifier.imePadding().widthIn(max = 1000.dp).fillMaxSize(.94f),
            shape = windowShape(), color = windowFill(MaterialTheme.colorScheme.surface)) {
            Column(Modifier.windowWallpaper().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(file.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                    actions()
                }
                Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    content()
                }
            }
        }
    }
}

private fun editorError(e: Exception, writing: Boolean): Int = when (e) {
    is CancellationException -> throw e
    is TextDocument.TooLarge -> R.string.fm_text_limit
    is TextDocument.Changed -> R.string.fm_changed
    else -> if (writing) R.string.fm_save_error else R.string.fm_text_error
}

@Composable
private fun TextEditor(request: FileRequest, close: () -> Unit) {
    var document by remember { mutableStateOf<TextDocument?>(null) }
    var draft by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val dirty = document != null && draft != document?.text
    fun exit() {
        if (saving) return
        if (dirty) discard = true else close()
    }
    LaunchedEffect(request) {
        try {
            val loaded = withContext(Dispatchers.IO) { TextDocument.read(request.file) }
            draft = loaded.text
            document = loaded
        } catch (e: Exception) {
            error = editorError(e, false)
        }
    }
    FileWindow(request.file, ::exit, actions = {
        TextButton(onClick = ::exit, enabled = !saving) { Text(uiStr(R.string.l_qm_close)) }
        Button(enabled = dirty && !saving, onClick = {
            val source = document ?: return@Button
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { source.save(request.file, draft) }
                } catch (e: Exception) {
                    error = editorError(e, true)
                    saving = false
                    return@launch
                }
                request.onChanged.run()
                close()
            }
        }) { Text(uiStr(R.string.layout_save)) }
    }) {
        Column(Modifier.fillMaxSize()) {
            error?.let { Text(uiStr(it), color = MaterialTheme.colorScheme.error) }
            if (document != null) {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxSize(), readOnly = saving,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
            } else if (error == null) CircularProgressIndicator()
        }
    }
    if (discard) AppearanceAlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(uiStr(R.string.fm_discard_title)) },
        dismissButton = { TextButton(onClick = { discard = false }) { Text(uiStr(R.string.l_qm_cancel)) } },
        confirmButton = { TextButton(onClick = close) { Text(uiStr(R.string.fm_discard)) } }
    )
}

private fun decodePhoto(file: File): Bitmap? {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 2048) decoder.setTargetSampleSize(1 + (longest - 1) / 2048)
        }
    }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, opts)
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2048) opts.inSampleSize *= 2
    return BitmapFactory.decodeFile(file.path, opts)
}

@Composable
private fun ImageViewer(file: File, close: () -> Unit) {
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        photo = withContext(Dispatchers.IO) {
            try { decodePhoto(file) } catch (_: Exception) { null }
        }
        loaded = true
    }
    FileWindow(file, close, actions = {
        TextButton(onClick = close) { Text(uiStr(R.string.l_qm_close)) }
    }) {
        val image = photo
        when {
            !loaded -> CircularProgressIndicator()
            image == null -> Text(uiStr(R.string.fm_image_error))
            else -> BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                var scale by remember { mutableStateOf(1f) }
                var offset by remember(constraints) { mutableStateOf(Offset.Zero) }
                val fit = minOf(constraints.maxWidth.toFloat() / image.width, constraints.maxHeight.toFloat() / image.height)
                val state = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    val x = (image.width * fit * scale - constraints.maxWidth).coerceAtLeast(0f) / 2
                    val y = (image.height * fit * scale - constraints.maxHeight).coerceAtLeast(0f) / 2
                    offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                }
                Image(image.asImageBitmap(), file.name, Modifier.fillMaxSize().transformable(state).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                })
            }
        }
    }
}
