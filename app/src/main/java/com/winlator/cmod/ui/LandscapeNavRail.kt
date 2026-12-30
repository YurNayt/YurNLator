package com.winlator.cmod.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceShape
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ComposeView
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.theme.accentOutlineColor

/**
 * Landscape: the bottom bar's tabs as a vertical bar on the right edge of the screen (same icons,
 * names and accent), drawn by MainActivity beside the screens so it stays put on a tab switch.
 */
object LandscapeNavRail {
    /** The selected tab (a main_menu_* id), set by MainActivity with the bottom bar's. */
    private val selected = mutableIntStateOf(0)
    private val bench = mutableStateOf(false)
    private val containers = mutableStateOf(true)
    private val artworkBehindRail = mutableStateOf(false)

    @JvmStatic fun select(menuItemId: Int) { selected.intValue = menuItemId }
    @JvmStatic fun setContainersVisible(visible: Boolean) { containers.value = visible }
    @JvmStatic fun setBenchVisible(visible: Boolean) { bench.value = visible }
    @JvmStatic fun setOnArtwork(onArtwork: Boolean) { artworkBehindRail.value = onArtwork }

    @JvmStatic
    fun install(activity: MainActivity, view: ComposeView?) {
        view ?: return
        view.setContent { WinZOverlayTheme { Rail(activity) } }
    }

    private class Tab(val id: Int, @DrawableRes val icon: Int, val label: Int)

    @Composable
    private fun Rail(activity: MainActivity) {
        val tabs = buildList {
            add(Tab(R.id.main_menu_stores, R.drawable.ui_nav_store, R.string.l_st_stores))
            add(Tab(R.id.main_menu_shortcuts, R.drawable.ui_nav_home, R.string.library))
            if (containers.value) add(Tab(R.id.main_menu_containers, R.drawable.ui_nav_grid, R.string.containers))
            add(Tab(R.id.main_menu_settings, R.drawable.ui_nav_settings, R.string.settings))
            if (bench.value) add(Tab(R.id.main_menu_bench, R.drawable.ui_nav_speed, R.string.l_nav_benchmark))
        }
        val colors = MaterialTheme.colorScheme
        val onArtwork = artworkBehindRail.value
        val outline = if (onArtwork) Color.White.copy(alpha = .30f)
            else Color(accentOutlineColor(colors.outlineVariant.toArgb(), colors.primary.toArgb()))
        val panel = WinlatorThemeManager.appearance
        val stroke = if (panel.panelOutlineEnabled) BorderStroke(panel.panelOutlineWidth.dp,
            if (panel.panelOutlineCustomColor) Color(panel.panelOutlineColor) else outline) else null
        val shape = appearanceShape(panel.panelRadius.dp)
        val fill = when {
            panel.panelColor != 0 -> Color(panel.panelColor)
            onArtwork -> Color.Black.copy(alpha = .50f)
            else -> colors.background
        }
        Box(
            Modifier.fillMaxHeight().width(dimensionResource(R.dimen.landscape_navigation_width))
                .padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.fillMaxWidth().appearanceSurfaceEffect(shape, panel = true)
                    .then(if (stroke == null) Modifier else Modifier.border(stroke, shape)).clip(shape)
                    .background(fill.copy(alpha = fill.alpha * panel.panelOpacity / 100f))
                    .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                for (tab in tabs) {
                    val on = selected.intValue == tab.id
                    val highlight = animateFloatAsState(
                        if (on) NavigationIconHighlightAlpha else 0f, tween(150), label = "Rail selection"
                    )
                    val accent = if (onArtwork) Color.White else colors.primary
                    val color = if (on) accent else if (onArtwork) Color.White.copy(alpha = .78f) else colors.onSurfaceVariant
                    Column(
                        Modifier
                            .clip(shape)
                            .clickable(interactionSource = null, indication = null) {
                                if (!on) activity.navigateToMainDestination(tab.id)
                            }
                            .padding(horizontal = 2.dp)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.width(NavigationIconHighlightWidth).height(NavigationIconHighlightHeight).background(
                                accent.copy(alpha = highlight.value),
                                RoundedCornerShape(50)
                            ),
                            contentAlignment = Alignment.Center
                        ) { Icon(painterResource(tab.icon), null, Modifier.size(23.dp), tint = color) }
                        Spacer(Modifier.height(3.dp))
                        Text(uiStr(tab.label), color = color, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
