package com.winlator.cmod.ui.components

import com.winlator.cmod.ui.isLandscapeTablet
import com.winlator.cmod.ui.theme.windowWallpaper
import com.winlator.cmod.ui.theme.windowFill
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.appearanceShape
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.children
import com.winlator.cmod.R
import com.winlator.cmod.ui.AppWindowMode
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Height of the video-memory limit picker (handle 48 + title 34 + 8 rows of 46 + gaps 48 + bottom
 * 18 dp): the sheet whose speed every sheet moves at.
 */
private const val REFERENCE_SHEET_DP = 516f

/** Window coordinates of the settings pane when it sits beside a category column. */
internal val LocalSettingsPaneBounds = staticCompositionLocalOf<Rect?> { null }

private class SheetLook(val containerColor: Color, val dragHandle: (@Composable () -> Unit)?)

/** What a sheet's content can do: close it the animated way (then onDismissRequest runs). */
interface MotionSheetScope {
    fun close()
}

/**
 * A bottom sheet like Material's ModalBottomSheet (same shape, colour, handle and dim), but its
 * slide up and away runs on the app's tunable "Picker windows" motion (Motion SHEET), which the
 * Material one doesn't allow. The dim behind it is derived from the sheet's position, so the two
 * never drift apart.
 *
 * Dragging the handle follows the finger 1:1. It closes past 40% of its height or on a downward
 * flick. Back and a tap on the dim close it.
 *
 * @param swipeDismissAtTop checks whether the sheet content is at its upper boundary.
 */
@Composable
fun MotionSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color = Color.Unspecified,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    header: (@Composable () -> Unit)? = null,
    showCloseButtonInBottomSheet: Boolean = false,
    dismissEnabled: Boolean = true,
    fillWindowWidth: Boolean = false,
    showCloseButtonInSideSheet: Boolean = true,
    swipeDismissAtTop: (() -> Boolean)? = null,
    content: @Composable ColumnScope.(MotionSheetScope) -> Unit
) {
    // Drawn inside the current window, over its content, instead of in a window of its own: a new
    // window takes the focus and makes the system show and hide its bars again, which cost a frame
    // in the middle of the slide (it paused and went on). The theme and the rest come along
    // through the parent composition. A window too small for it (a small dialog) gets a Dialog.
    val sheetColor = if (containerColor == Color.Unspecified)
        MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    else containerColor
    val root = rememberOverlayRoot()
    val paneBounds = LocalSettingsPaneBounds.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val latestContent = rememberUpdatedState(content)
    val latestDismiss = rememberUpdatedState(onDismissRequest)
    val latestHeader = rememberUpdatedState(header)
    if (root == null) {
        val closer = remember { mutableStateOf<(() -> Unit)?>(null) }
        Dialog(
            onDismissRequest = { if (dismissEnabled) closer.value?.invoke() ?: onDismissRequest() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
        ) {
            (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w ->
                LaunchedEffect(w) { w.setDimAmount(0f); w.setWindowAnimations(0) }
            }
            KeepDialogFullscreen()
            SheetBody(onDismissRequest, { closer.value = it }, SheetLook(sheetColor, dragHandle),
                dismissEnabled = dismissEnabled, header = header,
                showCloseButtonInBottomSheet = showCloseButtonInBottomSheet, fillWindowWidth = fillWindowWidth,
                swipeDismissAtTop = swipeDismissAtTop, content = content)
        }
        return
    }
    val sideBounds = paneBounds?.let { bounds ->
        val location = IntArray(2)
        root.getLocationInWindow(location)
        location[0] += root.paddingLeft
        location[1] += root.paddingTop
        val width = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(0)
        val height = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(0)
        val left = if (rtl) 0 else (bounds.left.roundToInt() - location[0]).coerceIn(0, width)
        val right = if (rtl) (bounds.right.roundToInt() - location[0]).coerceIn(0, width) else width
        val top = (bounds.top.roundToInt() - location[1]).coerceIn(0, height)
        val bottom = (bounds.bottom.roundToInt() - location[1]).coerceIn(top, height)
        IntRect(left, top, right, bottom).takeIf { it.width > 0 && it.height > 0 }
    }
    InWindowOverlay(root, bounds = sideBounds) {
        MotionSheetContent(
            onDismissRequest = { latestDismiss.value() },
            containerColor = sheetColor,
            dragHandle = dragHandle,
            dismissEnabled = dismissEnabled,
            side = sideBounds != null,
            header = if (header != null) ({ latestHeader.value?.invoke() }) else null,
            showCloseButtonInBottomSheet = showCloseButtonInBottomSheet,
            fillWindowWidth = fillWindowWidth,
            showCloseButtonInSideSheet = showCloseButtonInSideSheet,
            swipeDismissAtTop = swipeDismissAtTop
        ) { scope ->
            latestContent.value(this, scope)
        }
    }
}

/** Renders the sheet directly in a window that already hosts its own Compose content. */
@Composable
internal fun MotionSheetContent(
    onDismissRequest: () -> Unit,
    containerColor: Color = Color.Unspecified,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    dismissEnabled: Boolean = true,
    side: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    showCloseButtonInBottomSheet: Boolean = false,
    fillWindowWidth: Boolean = false,
    showCloseButtonInSideSheet: Boolean = true,
    swipeDismissAtTop: (() -> Boolean)? = null,
    content: @Composable ColumnScope.(MotionSheetScope) -> Unit
) {
    val sheetColor = if (containerColor == Color.Unspecified)
        MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    else containerColor
    var close by remember { mutableStateOf<(() -> Unit)?>(null) }
    BackHandler { if (dismissEnabled) close?.invoke() ?: onDismissRequest() }
    SheetBody(
        onDismissRequest, { close = it }, SheetLook(sheetColor, dragHandle),
        dismissEnabled = dismissEnabled,
        side = side,
        header = header,
        showCloseButtonInBottomSheet = showCloseButtonInBottomSheet,
        fillWindowWidth = fillWindowWidth,
        showCloseButtonInSideSheet = showCloseButtonInSideSheet,
        swipeDismissAtTop = swipeDismissAtTop,
        content = content
    )
}

/**
 * The window's content root to draw an overlay in, when the window covers (nearly) the whole
 * screen; null for a small dialog window, where an overlay would be cramped.
 */
@Composable
fun rememberOverlayRoot(): ViewGroup? {
    val host = LocalView.current
    return remember(host) {
        // Attach inside the same padded frame as the editor, including dialog windows.
        generateSequence(host) { it.parent as? View }
            .filterIsInstance<ViewGroup>().firstOrNull { AppWindowMode.isInsetRoot(it) }
            ?: (host.rootView.findViewById<ViewGroup>(android.R.id.content) ?: host.rootView as? ViewGroup)
            ?.takeIf { it.width >= host.resources.displayMetrics.widthPixels * 0.9f }
    }
}

/**
 * Draws [content] over [root]'s content in the same window, as part of this composition (theme,
 * back handling and the rest carry over). No window of its own: a new window takes the focus and
 * makes the system re-hide its bars, and resizing one as its content animates lags behind.
 */
@Composable
fun InWindowOverlay(root: ViewGroup, bounds: IntRect? = null, content: @Composable () -> Unit) {
    val parent = rememberCompositionContext()
    val latest = rememberUpdatedState(content)
    val width = bounds?.width ?: ViewGroup.LayoutParams.MATCH_PARENT
    val height = bounds?.height ?: ViewGroup.LayoutParams.MATCH_PARENT
    val left = bounds?.left ?: 0
    val top = bounds?.top ?: 0
    val overlay = remember(root, parent) {
        ComposeView(root.context).apply {
            setParentCompositionContext(parent)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { latest.value() }
        }
    }
    DisposableEffect(root, overlay) {
        val topZ = root.children.maxOfOrNull { it.z } ?: 0f
        // The frame has no touch target outside the settings pane.
        val host = FrameLayout(root.context).apply {
            addView(overlay, FrameLayout.LayoutParams(
                width,
                height,
                Gravity.TOP or Gravity.LEFT
            ).apply {
                leftMargin = left
                topMargin = top
            })
        }
        host.translationZ = topZ + host.resources.displayMetrics.density
        root.addView(host, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        onDispose {
            root.removeView(host)
            host.removeView(overlay)
        }
    }
    SideEffect {
        // Resizing for the IME must keep the same ComposeView and its focused text field.
        val params = overlay.layoutParams as FrameLayout.LayoutParams
        if (params.width != width || params.height != height || params.leftMargin != left || params.topMargin != top) {
            params.width = width
            params.height = height
            params.leftMargin = left
            params.topMargin = top
            overlay.layoutParams = params
        }
    }
}

@Composable
private fun SheetBody(onDismissRequest: () -> Unit, registerClose: (() -> Unit) -> Unit, look: SheetLook,
                      dismissEnabled: Boolean = true, side: Boolean = false,
                      header: (@Composable () -> Unit)? = null,
                      showCloseButtonInBottomSheet: Boolean = false,
                      fillWindowWidth: Boolean = false,
                      showCloseButtonInSideSheet: Boolean = true,
                      swipeDismissAtTop: (() -> Boolean)? = null,
                      content: @Composable ColumnScope.(MotionSheetScope) -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val canDismiss by rememberUpdatedState(dismissEnabled)
    val onDismiss by rememberUpdatedState(onDismissRequest)
    val configuration = LocalConfiguration.current
    val maxHeight = configuration.screenHeightDp.dp * 0.92f
    val sheetWidth = if (configuration.isLandscapeTablet)
        (configuration.screenWidthDp.dp * .8f).coerceIn(640.dp, 1040.dp) else 640.dp
    val endDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    var extentPx by remember { mutableIntStateOf(0) }
    // Distance below its resting place; starts far below until the sheet is measured.
    var offset by remember { mutableFloatStateOf(100_000f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var closing by remember { mutableStateOf(false) }
    val flickPx = with(density) { 900.dp.toPx() }

    // Every sheet takes the same time and covers the same way: it rises at most as far as the
    // video-memory limit picker is tall (REFERENCE_SHEET_DP), in the "Picker windows" length.
    // A taller sheet starts that far below its place and fades in on the way (its top would
    // otherwise appear out of nowhere); a shorter one rises its own height.
    val refPx = with(density) { REFERENCE_SHEET_DP.dp.toPx() }
    // A function, not a value: the remembered close / fling handlers must see the measured height.
    fun travel() = if (extentPx > 0) minOf(extentPx.toFloat(), refPx) else refPx
    val large = extentPx > refPx
    fun runTo(target: Float, waitForWindow: Boolean = false, then: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            if (waitForWindow) {
                withFrameNanos { }
                withFrameNanos { }
            }
            val from = offset.coerceAtMost(extentPx.toFloat())
            val c = Motion.curve(MotionKind.SHEET)
            // The full way takes the tuned length; what is left after a drag, its share of it.
            val ms = (c.ms * (kotlin.math.abs(target - from) / travel()).coerceAtMost(1f)).toInt().coerceAtLeast(60)
            // Going away starts at once (no slow start), like the variables list.
            val easing = if (target > 0f) CubicBezierEasing(0f, 0f, c.x2, c.y2) else c.easing()
            animate(from, target, animationSpec = tween(ms, easing = easing)) { v, _ -> offset = v }
            then?.invoke()
        }
    }
    val sheetScope = remember {
        object : MotionSheetScope {
            override fun close() {
                if (closing || !canDismiss) return
                closing = true
                if (extentPx == 0) {
                    job?.cancel()
                    onDismiss()
                    return
                }
                // Back the way it came: as far as it rose (further if it was dragged further).
                runTo(maxOf(offset, travel())) {
                    if (canDismiss) onDismiss() else {
                        closing = false
                        runTo(0f)
                    }
                }
            }
        }
    }
    fun settle(velocity: Float) {
        if (closing) return
        if (canDismiss && (velocity > flickPx || offset > travel() * 0.4f)) sheetScope.close() else runTo(0f)
    }

    // Open once measured, two frames later: the window hides the system bars as it appears, and
    // the first frames are spent on that and on composing the list.
    LaunchedEffect(extentPx > 0) {
        if (extentPx > 0 && !closing) {
            offset = minOf(extentPx.toFloat(), refPx)
            // Closing and dragging must be able to cancel the deferred opening too.
            runTo(0f, waitForWindow = true)
        }
    }
    LaunchedEffect(sheetScope) { registerClose { sheetScope.close() } }

    val portrait = !side && LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    val atTop by rememberUpdatedState(swipeDismissAtTop)
    val listDrag = if (!portrait || swipeDismissAtTop == null) Modifier else {
        val connection = remember {
            ListSheetDrag(
                isAtTop = { atTop?.invoke() == true },
                canDrag = { canDismiss && !closing },
                onDrag = { delta ->
                    job?.cancel()
                    offset = (offset + delta).coerceAtLeast(0f)
                },
                onRelease = ::settle
            )
        }
        Modifier.nestedScroll(connection).observeScrollGesture(
            connection,
            onStart = connection::startGesture,
            onFinish = {
                // A cancelled drag can end without a nested fling. Give normal release priority.
                val gesture = connection.gesture
                if (gesture != null) scope.launch {
                    withFrameNanos { }
                    connection.finishGesture(gesture)
                }
            }
        )
    }

    val fraction = if (extentPx > 0) 1f - (offset / travel()).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxSize()) {
        // Dim, as Material's (32 % black), following the sheet.
        if (!side) Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = fraction }
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sheetScope.close() }
        )
        val sheetRadius = WinlatorThemeManager.appearance(LocalContext.current).windowRadius.dp
        val sheetShape = if (sheetRadius == 0.dp) appearanceShape(sheetRadius) else if (side) RoundedCornerShape(
            topStart = sheetRadius,
            bottomStart = sheetRadius
        ) else RoundedCornerShape(
            topStart = sheetRadius,
            topEnd = sheetRadius
        )
        Surface(
            modifier = Modifier
                .align(if (side) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (side || fillWindowWidth) Modifier else Modifier.widthIn(max = sheetWidth))
                .fillMaxWidth()
                .then(if (side) Modifier.fillMaxHeight() else Modifier.heightIn(max = maxHeight))
                // The sheet's own size never depends on the system bars: they are hidden just after
                // it appears, and a bottom padding that vanished mid-slide made it drop ~48 dp and
                // look as if it stopped short and then moved on.
                .consumeWindowInsets(WindowInsets.systemBars)
                .onSizeChanged { extentPx = if (side) it.width else it.height }
                .graphicsLayer {
                    if (side) translationX = endDirection * offset.coerceAtLeast(0f)
                    else translationY = offset.coerceAtLeast(0f)
                    alpha = if (large) fraction else 1f
                }
                .then(listDrag),
            shape = sheetShape,
            color = windowFill(look.containerColor),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            border = if (side) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
        ) {
            Column(Modifier.fillMaxWidth().windowWallpaper()) {
                // The handle: drag the sheet from here at any time.
                if (!side) Box(
                    Modifier.fillMaxWidth().pointerInput(dismissEnabled, closing) {
                        if (!dismissEnabled || closing) return@pointerInput
                        val tracker = VelocityTracker()
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                if (canDismiss && !closing) {
                                    job?.cancel()
                                    tracker.resetTracking()
                                    total = offset
                                }
                            },
                            onDragEnd = { settle(tracker.calculateVelocity().y) },
                            onDragCancel = { settle(0f) }
                        ) { change, amount ->
                            if (!canDismiss || closing) return@detectVerticalDragGestures
                            change.consume()
                            total = (total + amount).coerceAtLeast(0f)
                            tracker.addPosition(change.uptimeMillis, Offset(0f, total))
                            offset = total
                        }
                    },
                    contentAlignment = Alignment.Center
                ) { look.dragHandle?.invoke() ?: Spacer(Modifier.height(16.dp)) }
                val showCloseButton = if (side) showCloseButtonInSideSheet else showCloseButtonInBottomSheet
                if (showCloseButton) {
                    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { header?.invoke() }
                        IconButton(onClick = sheetScope::close, enabled = dismissEnabled) {
                            Icon(Icons.Outlined.Close, uiStr(R.string.l_qm_close))
                        }
                    }
                } else header?.invoke()
                if (!side && header != null) Spacer(Modifier.height(8.dp))
                ScrollViewportRoot { content(sheetScope) }
            }
        }
    }
}

private class ListSheetDrag(
    private val isAtTop: () -> Boolean,
    private val canDrag: () -> Boolean,
    private val onDrag: (Float) -> Unit,
    private val onRelease: (Float) -> Unit
) : NestedScrollConnection {
    class Gesture(val atTop: Boolean) {
        var dragging: Boolean? = null
    }

    var gesture: Gesture? = null
        private set

    fun startGesture() {
        gesture?.let { finishGesture(it) }
        gesture = Gesture(atTop = isAtTop())
    }

    fun finishGesture(current: Gesture, velocity: Float = 0f) {
        if (gesture !== current) return
        gesture = null
        if (current.dragging == true) onRelease(velocity)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val current = gesture ?: return Offset.Zero
        val dy = available.y
        if (source != NestedScrollSource.UserInput || dy == 0f || !canDrag()) return Offset.Zero
        if (current.dragging == null) current.dragging = current.atTop && dy > 0f && isAtTop()
        if (current.dragging != true) return Offset.Zero

        onDrag(dy)
        return Offset(0f, dy)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val current = gesture ?: return Velocity.Zero
        if (current.dragging != true) return Velocity.Zero
        finishGesture(current, available.y)
        return Velocity(0f, available.y)
    }
}
