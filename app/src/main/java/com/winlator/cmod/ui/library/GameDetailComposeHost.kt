package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.bottomNavigationContentInset

import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.store.GameMetadata.DisplayName
import com.winlator.cmod.store.ShortcutArtwork
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface GameDetailCallbacks {
    fun onPlay()
    /** This launch only, as administrator (session/AdminRun). */
    fun onPlayAdmin() {}
    fun onConfigure()
    fun onArguments()
    fun onGameFolder()
    fun onFavorite(favorite: Boolean)
    fun onRemove()
    fun onPresets() {}
    fun onComponents() {}
}

/**
 * Game details with an artwork header in portrait and a full background in landscape.
 */
object GameDetailComposeHost {
    @JvmStatic
    fun create(context: Context, state: GameDetailUiState, callbacks: GameDetailCallbacks): ComposeView {
        applyAppFullscreen(context as? MainActivity)
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme { GameDetailScreen(state, callbacks) } }
        }
    }
}

class GameDetailUiState(
    title: DisplayName,
    subtitle: String,
    favorite: Boolean,
    shortcut: Shortcut?
) {
    val title: MutableState<DisplayName> = mutableStateOf(title)
    val subtitle: MutableState<String> = mutableStateOf(subtitle)
    val favorite: MutableState<Boolean> = mutableStateOf(favorite)

    // Keep the displayed stats source stable during rename; stats migration is a separate task.
    val statsShortcut: Shortcut? = shortcut

    val artworkShortcut = mutableStateOf(shortcut)

    fun updateShortcut(title: DisplayName, shortcut: Shortcut) {
        this.title.value = title
        artworkShortcut.value = shortcut
    }
}

@Composable
private fun GameDetailScreen(state: GameDetailUiState, callbacks: GameDetailCallbacks) {
    val title = state.title.value
    val subtitle = state.subtitle.value
    val shortcut = state.statsShortcut
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val activity = LocalContext.current as? MainActivity
    val context = LocalContext.current.applicationContext
    if (landscape) KeepLandscapeChromeHidden(activity, restoreChromeOnPortrait = false)
    // Landscape only: in portrait the page is a layer over the top bar (GameDetailFragment).
    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose { }
    }
    val artworkShortcut = state.artworkShortcut.value
    val artworkPath = if (!landscape) key(artworkShortcut) {
        val current = artworkShortcut
        val kinds = listOf(ShortcutArtwork.Kind.DETAIL_BANNER, ShortcutArtwork.Kind.BANNER, ShortcutArtwork.Kind.COVER)
        val cached = kinds.map { kind -> current?.let { ShortcutArtwork.cached(context, it, kind) } }
        val firstReady = cached.indexOfFirst { it != null }.let { if (it < 0) kinds.size else it }
        val path by produceState(cached.getOrNull(firstReady)?.path) {
            val shortcutForArtwork = current ?: return@produceState
            fun request(index: Int) {
                if (index >= firstReady) return
                ShortcutArtwork.request(context, shortcutForArtwork, kinds[index]) { file ->
                    if (file != null) value = file.path else request(index + 1)
                }
            }
            request(0)
        }
        path
    } else null
    val fallback = artworkShortcut?.icon
    // Counted again when the page comes back from a game.
    var resumed by remember { mutableIntStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val stats by produceState(GameStats(), shortcut?.file?.path, resumed) {
        if (shortcut == null) return@produceState
        val basic = withContext(Dispatchers.IO) { GameStatsLoader.load(context, shortcut) }
        value = basic
        value = basic.copy(sizeText = withContext(Dispatchers.IO) { GameStatsLoader.size(context, shortcut) })
    }
    val favorite = state.favorite.value
    val toggle = { state.favorite.value = !state.favorite.value; callbacks.onFavorite(state.favorite.value) }
    if (landscape) LandscapeDetail(title, subtitle, artworkShortcut, favorite, stats, callbacks, toggle)
    else PortraitDetail(title, subtitle, artworkPath, fallback, favorite, stats, callbacks, toggle)
}

@Composable
private fun DetailTitle(title: DisplayName, subtitle: String, style: TextStyle) {
    ShortcutTitle.Lines(title, color = Color.White, style = style, fontWeight = FontWeight.Bold)
    Text(subtitle, color = Color.White.copy(.75f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
}

@Composable
private fun ArtControls(favorite: Boolean, toggle: () -> Unit) {
    val activity = LocalContext.current as? androidx.activity.ComponentActivity
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        ArtButton({ activity?.onBackPressedDispatcher?.onBackPressed() }) {
            Icon(Icons.Outlined.ArrowBack, uiStr(R.string.l_lib_back))
        }
        ArtButton(toggle) {
            Icon(if (favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, uiStr(R.string.l_lib_favorite))
        }
    }
}

@Composable
private fun ArtButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(onClick, Modifier.size(44.dp), shape = RoundedCornerShape(12.dp), color = Color.Black.copy(.55f), contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(.18f))) { Box(contentAlignment = Alignment.Center) { content() } }
}

@Composable
private fun LandscapeDetail(title: DisplayName, subtitle: String, artworkShortcut: Shortcut?, favorite: Boolean, stats: GameStats,
                            callbacks: GameDetailCallbacks, toggle: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val artworkPath = landscapeDetailArtwork(artworkShortcut, constraints.maxWidth, constraints.maxHeight)
        ArtworkCompat(
            artworkPath, artworkShortcut?.icon, Modifier.matchParentSize(),
            contentScale = if (artworkPath == null) ContentScale.Fit else ContentScale.Crop,
            alignment = Alignment.TopCenter
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color.Black.copy(.58f), Color.Black.copy(.12f), Color.Black.copy(.74f))
        )))
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 70.dp)) {
                Column(Modifier.fillMaxWidth().padding(start = 76.dp, end = 76.dp, top = 14.dp, bottom = 8.dp)) {
                    DetailTitle(title, subtitle, MaterialTheme.typography.headlineLarge)
                }
                ArtControls(favorite, toggle)
            }
            Row(
                Modifier.fillMaxWidth().weight(1f).padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Column(Modifier.weight(.9f).verticalScroll(rememberScrollState())) {
                    StatsGrid(stats, twoColumnWidth = 200.dp, onArtwork = true)
                }
                Surface(
                    Modifier.weight(1.1f),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Black.copy(.68f),
                    border = BorderStroke(1.dp, Color.White.copy(.18f))
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlayRow(callbacks, onArtwork = true)
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TileAction(Icons.Outlined.Settings, uiStr(R.string.l_lib_configure), Modifier.weight(1f), callbacks::onConfigure)
                            TileAction(Icons.Outlined.Dns, uiStr(R.string.l_gd_container), Modifier.weight(1f), callbacks::onArguments)
                            TileAction(Icons.Outlined.Public, uiStr(R.string.l_gd_presets), Modifier.weight(1f), callbacks::onPresets)
                        }
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TileAction(Icons.Outlined.Extension, uiStr(R.string.l_gd_components), Modifier.weight(1f), callbacks::onComponents)
                            TileAction(Icons.Outlined.Folder, uiStr(R.string.l_lib_game_folder), Modifier.weight(1f), callbacks::onGameFolder)
                            TileAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ctr_remove), Modifier.weight(1f), callbacks::onRemove, true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortraitDetail(title: DisplayName, subtitle: String, artworkPath: String?, fallback: Bitmap?, favorite: Boolean, stats: GameStats,
                           callbacks: GameDetailCallbacks, toggle: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.28f)) {
            ArtworkCompat(artworkPath, fallback, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(Color.Black.copy(.12f), Color.Transparent, Color.Black.copy(.88f))
            )))
            ArtControls(favorite, toggle)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp)) {
                DetailTitle(title, subtitle, MaterialTheme.typography.headlineMedium)
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StatsGrid(stats, Modifier.fillMaxWidth())
            PlayRow(callbacks)
            DetailAction(Icons.Outlined.Settings, uiStr(R.string.l_lib_configure), callbacks::onConfigure)
            DetailAction(Icons.Outlined.Dns, uiStr(R.string.l_lib_enter_container), callbacks::onArguments)
            DetailAction(Icons.Outlined.Public, uiStr(R.string.l_lib_community_presets), callbacks::onPresets)
            DetailAction(Icons.Outlined.Extension, uiStr(R.string.l_lib_windows_components), callbacks::onComponents)
            DetailAction(Icons.Outlined.Folder, uiStr(R.string.l_lib_game_folder), callbacks::onGameFolder)
            DetailAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ctr_remove), callbacks::onRemove, true)
            Spacer(Modifier.height(bottomNavigationContentInset()))
        }
    }
}

/** Play, and next to it the same launch as administrator. */
@Composable
private fun PlayRow(callbacks: GameDetailCallbacks, onArtwork: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(callbacks::onPlay, Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
            Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp))
            Text(uiStr(R.string.l_lib_play), fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Surface(callbacks::onPlayAdmin, Modifier.size(52.dp), shape = RoundedCornerShape(12.dp),
            color = if (onArtwork) Color.White.copy(.10f) else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.16f) else MaterialTheme.colorScheme.outlineVariant)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.AdminPanelSettings, uiStr(R.string.l_gd_run_admin)) }
        }
    }
}

@Composable
private fun TileAction(icon: ImageVector, label: String, modifier: Modifier, click: () -> Unit, destructive: Boolean = false) {
    Surface(click, modifier.fillMaxHeight(), shape = RoundedCornerShape(12.dp), color = Color.White.copy(.10f),
        contentColor = if (destructive) MaterialTheme.colorScheme.errorContainer else Color.White,
        border = BorderStroke(1.dp, Color.White.copy(.16f))) {
        Column(Modifier.padding(horizontal = 3.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, null, Modifier.size(23.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DetailAction(icon: ImageVector, label: String, click: () -> Unit, destructive: Boolean = false) {
    Surface(click, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null); Spacer(Modifier.width(12.dp)); Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

private data class Stat(val icon: ImageVector, val label: String, val value: String)

@Composable
private fun StatsGrid(stats: GameStats, modifier: Modifier = Modifier, twoColumnWidth: Dp = 280.dp, onArtwork: Boolean = false) {
    val entries = buildList {
        add(Stat(Icons.Outlined.Schedule, uiStr(R.string.l_gd_playtime), if (stats.playtimeMillis > 0) formatPlaytime(stats.playtimeMillis) else "—"))
        add(Stat(Icons.Outlined.SportsEsports, uiStr(R.string.l_gd_launches), stats.playCount.toString()))
        add(Stat(Icons.Outlined.History, uiStr(R.string.l_gd_last_played), if (stats.lastPlayedMillis > 0) formatLastPlayed(stats.lastPlayedMillis) else "—"))
        stats.sizeText?.let { add(Stat(Icons.Outlined.Storage, uiStr(R.string.l_gd_size), it)) }
        when (stats.store) {
            "steam" -> add(Stat(Icons.Outlined.Storefront, uiStr(R.string.l_gd_store), "Steam"))
            "epic" -> add(Stat(Icons.Outlined.Storefront, uiStr(R.string.l_gd_store), "Epic Games"))
        }
    }
    BoxWithConstraints(modifier) {
        val columns = if (maxWidth >= twoColumnWidth && LocalConfiguration.current.fontScale <= 1.3f) 2 else 1
        val showIcons = maxWidth >= 280.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { e ->
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                            color = if (onArtwork) Color.Black.copy(.68f) else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.16f) else MaterialTheme.colorScheme.outlineVariant)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (showIcons) { Icon(e.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
                                Column(Modifier.weight(1f)) {
                                    Text(e.label, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(.7f), maxLines = 1)
                                    Text(e.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (row.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
