package com.winlator.cmod.ui

import com.winlator.cmod.ui.theme.windowWallpaper
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.ui.components.selectionTileBorder
import com.winlator.cmod.ui.theme.WinZTheme
import java.util.function.Consumer

class FileManagerLocations(context: Context) {
    data class Location(val title: String, val detail: String, val open: Runnable)
    private data class Picker(
        val title: String,
        val containers: List<Container>,
        val onSelected: Consumer<Container>
    )

    private var picker by mutableStateOf<Picker?>(null)

    private var fileRequest by mutableStateOf<FileRequest?>(null)
    val hasFileDialog get() = fileRequest != null

    fun showFileDialog(file: java.io.File, operation: FileOperation, onChanged: Runnable, onClosed: Runnable) {
        fileRequest = FileRequest(file, operation, onChanged, onClosed)
    }

    val pickerView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            WinZTheme {
                fileRequest?.let { request ->
                    FileManagerDialog(request) {
                        fileRequest = null
                        request.onClosed.run()
                    }
                }
                picker?.let { request ->
                    AppearanceAlertDialog(
                        onDismissRequest = { picker = null },
                        title = { Text(request.title) },
                        text = {
                            LazyColumn(
                                Modifier.heightIn(max = 300.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(request.containers, key = { it.id }) { container ->
                                    LocationRow(Icons.Outlined.Dns, container.name, container.wineVersion, {
                                        picker = null
                                        request.onSelected.accept(container)
                                    })
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { picker = null }) { Text(uiStr(R.string.l_qm_cancel)) }
                        }
                    )
                }
            }
        }
    }

    val homeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }

    fun chooseContainer(title: String, containers: List<Container>, onSelected: Consumer<Container>) {
        picker = Picker(title, containers.toList(), onSelected)
    }

    fun showHome(
        landscape: Boolean,
        drives: List<Location>,
        favorite: Location?,
        external: List<Location>,
        scan: Location,
        onClose: Runnable,
        onChooseFavorite: Runnable,
        onRemoveFavorite: Runnable
    ) {
        val icons = listOf(Icons.Outlined.Storage, Icons.Outlined.FolderOpen, Icons.Outlined.Dns, Icons.Outlined.Storage)
        homeView.setContent {
            WinZTheme {
                val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
                val driveColumns = if (tablet) 4 else 2
                val driveRowWidth = if (tablet) 720.dp else 360.dp
                Surface(Modifier.fillMaxSize(), color = windowFill(MaterialTheme.colorScheme.background)) {
                    LazyColumn(
                        Modifier.fillMaxSize().windowWallpaper().padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(bottom = if (landscape) 16.dp else 90.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onClose::run) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.l_fm_close))
                                }
                                Text(uiStr(R.string.l_set_file_manager), Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        drives.withIndex().chunked(driveColumns).forEach { group ->
                            item {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Row(Modifier.widthIn(max = driveRowWidth).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        for ((index, drive) in group) {
                                            Surface(
                                                onClick = drive.open::run,
                                                modifier = Modifier.weight(1f).aspectRatio(1f),
                                                shape = MaterialTheme.shapes.large,
                                                color = MaterialTheme.colorScheme.surface,
                                                border = MaterialTheme.colorScheme.selectionTileBorder(false)
                                            ) {
                                                Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                        Icon(icons[index], null, Modifier.size(26.dp),
                                                            tint = MaterialTheme.colorScheme.primary)
                                                        Text(drive.title, style = MaterialTheme.typography.titleSmall,
                                                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        Text(drive.detail, style = MaterialTheme.typography.bodySmall,
                                                            textAlign = TextAlign.Center,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            if (favorite != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) {
                                        LocationRow(Icons.Outlined.Star, favorite.title, favorite.detail, favorite.open::run)
                                    }
                                    IconButton(onClick = onChooseFavorite::run) {
                                        Icon(Icons.Outlined.Edit, uiStr(R.string.l_fm_set_favorite_folder))
                                    }
                                    IconButton(onClick = onRemoveFavorite::run) {
                                        Icon(Icons.Outlined.Close, uiStr(R.string.l_fm_remove_favorite_folder))
                                    }
                                }
                            } else {
                                LocationRow(Icons.Outlined.StarBorder, uiStr(R.string.l_fm_favorite_folder),
                                    uiStr(R.string.l_drv_choose_folder), onChooseFavorite::run)
                            }
                        }
                        items(external, key = { it.detail }) { location ->
                            LocationRow(Icons.Outlined.Storage, location.title, location.detail, location.open::run)
                        }
                        item {
                            LocationRow(Icons.Outlined.Storage, scan.title, scan.detail, scan.open::run)
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun LocationRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = colors.selectionTileBorder(false)
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
        }
    }
}
