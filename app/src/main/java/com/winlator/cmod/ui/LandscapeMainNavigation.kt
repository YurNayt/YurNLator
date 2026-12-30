package com.winlator.cmod.ui

import com.winlator.cmod.ui.uiStr
import androidx.compose.material.icons.outlined.Speed
import android.app.Activity
import android.content.res.Configuration
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.drawerlayout.widget.DrawerLayout
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R

internal val Configuration.isLandscapeTablet: Boolean
    get() = smallestScreenWidthDp >= 600 && screenWidthDp > screenHeightDp

fun applyAppFullscreen(activity: Activity?) {
    if (activity == null || activity is MainActivity) return
    AppWindowMode.applyEdgeToEdge(activity.window)
}

@Composable
fun KeepLandscapeChromeHidden(activity: MainActivity?, restoreChromeOnPortrait: Boolean = true) {
    DisposableEffect(activity, restoreChromeOnPortrait) {
        val toolbar = activity?.findViewById<View>(R.id.Toolbar)
        val bottomNavigation = activity?.findViewById<View>(R.id.BottomNavigation)
        val drawer = activity?.findViewById<DrawerLayout>(R.id.DrawerLayout)
        val decor = activity?.window?.decorView

        fun forceLandscapeChrome() {
            if (activity?.resources?.configuration?.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                toolbar?.visibility = View.GONE
                bottomNavigation?.visibility = View.GONE
                drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            }
        }

        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            forceLandscapeChrome()
            true
        }

        applyAppFullscreen(activity)
        forceLandscapeChrome()
        decor?.viewTreeObserver?.addOnPreDrawListener(preDrawListener)

        onDispose {
            if (decor?.viewTreeObserver?.isAlive == true) {
                decor.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            }
            if (restoreChromeOnPortrait &&
                activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE
            ) {
                activity?.setMainToolbarVisible(true)
                activity?.setBottomNavigationVisible(true)
                // The side menu stays closed: every item of it is in the bottom bar / Settings.
                drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            }
        }
    }

    LaunchedEffect(activity) {
        applyAppFullscreen(activity)
        activity?.setBottomNavigationVisible(false)
        activity?.setMainToolbarVisible(false)
        withFrameNanos { }
        applyAppFullscreen(activity)
        activity?.setBottomNavigationVisible(false)
        activity?.setMainToolbarVisible(false)
    }
}

@Composable
fun LandscapeMainNavigation(
    activity: MainActivity?,
    selected: Int,
    title: String,
    modifier: Modifier = Modifier,
    actionIcon: ImageVector? = null,
    actionDescription: String = "Action",
    onAction: (() -> Unit)? = null
) {
    KeepLandscapeChromeHidden(activity)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.weight(1f))
        if (actionIcon != null && onAction != null) {
            Destination(actionIcon, actionDescription, false, onAction)
        }
        // The tabs are the bar on the right (LandscapeNavRail).
    }
}

@Composable
private fun Destination(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val whiteTheme = MaterialTheme.colorScheme.background.luminance() > .65f
    val normalIcon = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onBackground.copy(alpha = .68f)
    val iconColor = if (whiteTheme) Color.White else normalIcon
    val selectedBackground = MaterialTheme.colorScheme.primary.copy(alpha = .12f)
    val background = if (whiteTheme) {
        Color.Black.copy(alpha = if (selected) .90f else .78f)
    } else if (selected) selectedBackground else Color.Transparent

    Surface(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 3.dp),
        shape = MaterialTheme.shapes.medium,
        color = background,
        contentColor = iconColor
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(icon, description, modifier = Modifier.size(23.dp))
        }
    }
}
