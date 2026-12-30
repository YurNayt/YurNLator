package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.theme.ActionIconSurface
import androidx.compose.runtime.getValue
import com.winlator.cmod.ui.uiStr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.drawerlayout.widget.DrawerLayout
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.components.selectionTileBorder
import kotlinx.coroutines.flow.drop
import kotlin.math.absoluteValue

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LandscapePagerCore(
    items: List<LibraryItem>,
    selectedItemId: String?,
    callbacks: LibraryCallbacks,
    onSelection: (String) -> Unit,
    railInset: Dp,
    header: @Composable () -> Unit,
    footerActions: @Composable (LibraryItem) -> Unit
) {
    val visibleIds = items.map { it.id }
    val selectedPage = selectedItemId?.let(visibleIds::indexOf) ?: -1
    val pager = rememberPagerState(initialPage = selectedPage.coerceAtLeast(0), pageCount = { items.size })
    val item = items[pager.currentPage.coerceIn(items.indices)]
    val activity = LocalContext.current as? MainActivity

    KeepLandscapeChromeHidden(activity)

    DisposableEffect(activity) {
        val drawer = activity?.findViewById<DrawerLayout>(R.id.DrawerLayout)
        drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        onDispose {
            if (activity?.resources?.configuration?.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                // The side menu stays closed: every item of it is in the bottom bar / Settings.
                drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            }
        }
    }

    val latestOnSelection by rememberUpdatedState(onSelection)
    LaunchedEffect(pager, visibleIds, selectedItemId) {
        // Restore the selection before observing swipes, so a programmatic move is not saved.
        if (selectedPage >= 0 && pager.currentPage != selectedPage) pager.scrollToPage(selectedPage)
        snapshotFlow { pager.settledPage }
            .drop(1)
            .collect { page ->
                visibleIds.getOrNull(page)?.let(latestOnSelection)
            }
    }

    LaunchedEffect(item.id, item.shortcutPath, item.executablePath) {
        if (item.detailBannerPath == null) callbacks.onArtworkNeeded(item.shortcutPath, "detailBanner")
        if (item.detailCapsulePath == null) callbacks.onArtworkNeeded(item.shortcutPath, "detailCapsule")
        if (item.bannerPath == null) callbacks.onArtworkNeeded(item.shortcutPath, "banner")
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val artworkPath = landscapeArtworkFromPaths(
            listOfNotNull(item.detailBannerPath, item.detailCapsulePath, item.bannerPath, item.coverPath),
            constraints.maxWidth, constraints.maxHeight
        )
        LandscapeArtworkBackdrop(artworkPath, item.fallbackIcon)
        val compact = maxWidth - railInset < 720.dp || maxHeight < 460.dp
        Column(Modifier.fillMaxSize().padding(end = railInset, bottom = 12.dp)) {
            header()
            Spacer(Modifier.size(9.dp))
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.Center
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    val pageWidth = carouselCoverWidth(maxWidth.value, maxHeight.value).dp
                    val coverHeight = pageWidth * 1.5f
                    // Leave room to snap the last game to the leading edge.
                    val trailingPadding = (maxWidth - pageWidth).coerceAtLeast(0.dp)

                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth().height(coverHeight),
                        pageSize = PageSize.Fixed(pageWidth),
                        pageSpacing = COVER_GAP_DP.dp,
                        contentPadding = PaddingValues(end = trailingPadding),
                        verticalAlignment = Alignment.Top,
                        userScrollEnabled = items.size > 1,
                        beyondViewportPageCount = 2,
                        snapPosition = SnapPosition.Start,
                        key = { page -> items.getOrNull(page)?.id ?: "stale-library-page-$page" }
                    ) { page ->
                        val candidate = items.getOrNull(page) ?: return@HorizontalPager
                        LaunchedEffect(candidate.id, candidate.shortcutPath, candidate.executablePath) {
                            if (candidate.coverPath == null) callbacks.onArtworkNeeded(candidate.shortcutPath, "cover")
                        }
                        val pageOffset = ((pager.currentPage - page) + pager.currentPageOffsetFraction)
                            .absoluteValue
                            .coerceIn(0f, 1f)
                        val cardScale = 1f - (0.08f * pageOffset)
                        val selected = pageOffset < 0.5f
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Surface(
                                onClick = { callbacks.onOpen(candidate.shortcutPath) },
                                modifier = Modifier.size(pageWidth * cardScale, coverHeight * cardScale),
                                shape = MaterialTheme.shapes.medium,
                                color = Color.Black.copy(.30f),
                                border = MaterialTheme.colorScheme.selectionTileBorder(selected, onArtwork = true)
                            ) {
                                Box {
                                    ArtworkCompat(candidate.coverPath ?: candidate.iconPath, candidate.fallbackIcon, Modifier.fillMaxSize(), ContentScale.Crop)
                                    com.winlator.cmod.store.StoreBadge(candidate.store, Modifier.align(Alignment.TopStart).padding(10.dp), 26.dp)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 14.dp, end = 76.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        ShortcutTitle.Lines(item.displayName, color = Color.White,
                            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold, outlined = true)
                        Text(item.containerName, color = Color.White.copy(.85f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (compact) {
                        ActionIconSurface(
                            onClick = { callbacks.onOpen(item.shortcutPath) }, size = 44.dp, shape = CircleShape,
                            color = Color.White.copy(.20f), contentColor = Color.White
                        ) { Icon(Icons.Outlined.Info, uiStr(R.string.l_lib_view_details)) }
                    } else {
                        Surface(
                            onClick = { callbacks.onOpen(item.shortcutPath) },
                            shape = MaterialTheme.shapes.medium,
                            color = Color.White.copy(.20f),
                            contentColor = Color.White,
                            border = BorderStroke(1.dp, Color.White.copy(.22f))
                        ) { Text(uiStr(R.string.l_lib_view_details), Modifier.padding(horizontal = 21.dp, vertical = 11.dp)) }
                    }
                    ActionIconSurface(
                        onClick = { callbacks.onRun(item.shortcutPath) }, size = 44.dp, shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) { Icon(Icons.Outlined.PlayArrow, uiStr(R.string.l_lib_play)) }
                    footerActions(item)
                }
            }
        }
    }
}
