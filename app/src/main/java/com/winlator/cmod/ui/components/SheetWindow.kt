package com.winlator.cmod.ui.components

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import com.winlator.cmod.ui.AppWindowMode
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType
import com.winlator.cmod.ui.theme.winlatorColorScheme

internal fun ComponentDialog.showEdgeToEdge(transparentBackground: Boolean = false, content: @Composable () -> Unit) {
    val dialogWindow = checkNotNull(window)
    val theme = WinlatorThemeManager.currentTheme(context)
    val background = if (transparentBackground) Color.TRANSPARENT else winlatorColorScheme(theme).background.toArgb()
    dialogWindow.setBackgroundDrawable(ColorDrawable(background))
    if (transparentBackground) dialogWindow.setWindowAnimations(0)
    dialogWindow.decorView.setPadding(0, 0, 0, 0)
    dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
    dialogWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    AppWindowMode.applyEdgeToEdge(dialogWindow)
    WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).apply {
        isAppearanceLightStatusBars = theme == WinlatorThemeType.WHITE
        isAppearanceLightNavigationBars = theme == WinlatorThemeType.WHITE
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        dialogWindow.attributes = dialogWindow.attributes.apply { fitInsetsTypes = 0 }
    }

    val root = FrameLayout(context)
    root.addView(
        ComposeView(context).apply {
            setContent { if (transparentBackground) WinZOverlayTheme(content) else WinZTheme(content) }
        },
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    )
    // The Compose panel uses the animated IME inset itself.
    AppWindowMode.installContentInsets(root, true, false)
    setContentView(root)
    dialogWindow.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    dialogWindow.decorView.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
        if (hasFocus) {
            AppWindowMode.apply(context, dialogWindow)
            ViewCompat.requestApplyInsets(root)
        }
    }
    show()
}

/** Keeps the input panel in a stable window while the editor behind it resizes. */
@Composable
internal fun LandscapeInputSheet(
    onDismissRequest: () -> Unit,
    minimumHeight: Dp,
    header: (@Composable () -> Unit)? = null,
    showCloseButton: Boolean = true,
    content: @Composable ColumnScope.(MotionSheetScope) -> Unit
) {
    StableInputSheet(onDismissRequest, landscape = true, minimumHeight = minimumHeight,
        header = header, showCloseButton = showCloseButton, content = content)
}

/** A single window owns the keyboard inset. Editor bounds are captured when the sheet opens. */
@Composable
internal fun StableInputSheet(
    onDismissRequest: () -> Unit,
    landscape: Boolean,
    minimumHeight: Dp,
    header: (@Composable () -> Unit)? = null,
    showCloseButton: Boolean = true,
    landscapeBottomPadding: Dp = 8.dp,
    landscapeMinWidth: Dp = 0.dp,
    landscapeMaxWidth: Dp = Dp.Infinity,
    swipeDismissAtTop: (() -> Boolean)? = null,
    content: @Composable ColumnScope.(MotionSheetScope) -> Unit
) {
    val context = LocalContext.current
    val currentBounds = LocalSettingsPaneBounds.current
    val anchor = remember(context, landscape) { currentBounds?.takeIf { it.width > 0 && it.height > 0 } }
    val latestAnchor = rememberUpdatedState(anchor)
    val latestLandscape = rememberUpdatedState(landscape)
    val latestMinWidth = rememberUpdatedState(landscapeMinWidth)
    val latestMaxWidth = rememberUpdatedState(landscapeMaxWidth)
    val latestHeader = rememberUpdatedState(header)
    val latestContent = rememberUpdatedState(content)
    val latestDismiss = rememberUpdatedState(onDismissRequest)
    val latestSwipe = rememberUpdatedState(swipeDismissAtTop)

    DisposableEffect(context) {
        val dialog = ComponentDialog(context)
        dialog.setOnDismissListener { latestDismiss.value() }
        dialog.showEdgeToEdge(transparentBackground = true) {
            val side = latestLandscape.value
            val sheet: @Composable () -> Unit = {
                MotionSheetContent(
                    onDismissRequest = dialog::dismiss,
                    side = side,
                    header = latestHeader.value,
                    showCloseButtonInBottomSheet = showCloseButton,
                    showCloseButtonInSideSheet = showCloseButton,
                    swipeDismissAtTop = latestSwipe.value
                ) { scope ->
                    latestContent.value(this, scope)
                }
            }
            if (side) {
                LandscapeSheetPane(
                    latestAnchor.value, minimumHeight, landscapeBottomPadding,
                    minWidth = latestMinWidth.value, maxPanelWidth = latestMaxWidth.value,
                    content = sheet
                )
            } else {
                Box(Modifier.fillMaxSize().imePadding()) { sheet() }
            }
        }
        onDispose {
            dialog.setOnDismissListener(null)
            dialog.dismiss()
        }
    }
}

@Composable
internal fun LandscapeSheetPane(
    paneBounds: Rect?,
    minimumHeight: Dp,
    bottomPadding: Dp = 8.dp,
    minWidth: Dp = 0.dp,
    maxPanelWidth: Dp = Dp.Infinity,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val density = LocalDensity.current
        val width = with(density) {
            if (paneBounds == null) maxWidth * 0.68f
            else if (LocalLayoutDirection.current == LayoutDirection.Ltr) maxWidth - paneBounds.left.toDp()
            else paneBounds.right.toDp()
        }.coerceIn(
            maxOf(maxWidth * 0.5f, minWidth).coerceAtMost(minOf(maxWidth, maxPanelWidth)),
            minOf(maxWidth, maxPanelWidth)
        )
        val top = paneBounds?.let { with(density) { it.top.toDp() } } ?: 12.dp
        val topLimit = (maxHeight - minimumHeight).coerceAtLeast(0.dp)
        Box(
            Modifier.align(Alignment.TopEnd).width(width).fillMaxHeight()
                .padding(top = top.coerceIn(0.dp, topLimit), bottom = bottomPadding)
        ) { content() }
    }
}

/**
 * Sheets and full-screen dialogs open in their own window, which by default shows the
 * status / navigation bars while the app runs fullscreen. The bars appearing made the
 * screen behind jump. Call this inside the sheet / dialog content to keep it fullscreen.
 */
@Composable
fun KeepDialogFullscreen(fullWindow: Boolean = false) {
    val view = LocalView.current
    DisposableEffect(view, fullWindow) {
        var v: Any? = view
        var window: android.view.Window? = null
        while (v != null && window == null) {
            window = (v as? DialogWindowProvider)?.window
            v = (v as? View)?.parent
        }
        window?.let { w ->
            if (!fullWindow && !AppWindowMode.isFullscreen(view.context)) {
                WindowCompat.setDecorFitsSystemWindows(w, true)
                AppWindowMode.apply(view.context, w)
                return@let
            }
            AppWindowMode.applyEdgeToEdge(w)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                w.attributes = w.attributes.apply { fitInsetsTypes = 0 }
            }
            w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        }
        onDispose { }
    }
}
