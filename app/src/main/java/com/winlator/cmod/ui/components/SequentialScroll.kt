package com.winlator.cmod.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

internal class ScrollViewport(val state: ScrollState) {
    var coordinates: LayoutCoordinates? = null
    val children = mutableSetOf<ScrollableState>()

    val isAtTop: Boolean
        get() = !state.canScrollBackward && children.none { it.canScrollBackward }
}

private val LocalScrollViewport = staticCompositionLocalOf<ScrollViewport?> { null }

@Composable
internal fun rememberScrollViewport(state: ScrollState = rememberScrollState()): ScrollViewport =
    remember(state) { ScrollViewport(state) }

@Composable
internal fun SequentialScrollColumn(
    modifier: Modifier = Modifier,
    viewport: ScrollViewport = rememberScrollViewport(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    verticalContentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val nestedModifier = sequentialScrollChild(viewport.state)
    Box(
        modifier.then(nestedModifier).onGloballyPositioned { viewport.coordinates = it },
        // The scroll surface also owns gestures that start in the empty part of the viewport.
        propagateMinConstraints = true
    ) {
        CompositionLocalProvider(LocalScrollViewport provides viewport) {
            Column(
                Modifier.verticalScroll(viewport.state).padding(vertical = verticalContentPadding),
                verticalArrangement = verticalArrangement,
                content = content
            )
        }
    }
}

/** A popup or sheet starts a new scroll hierarchy even if it inherits its caller's composition. */
@Composable
internal fun ScrollViewportRoot(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalScrollViewport provides null, content = content)
}

@Composable
internal fun sequentialScrollChild(state: ScrollableState): Modifier {
    val viewport = LocalScrollViewport.current ?: return Modifier
    val connection = remember(viewport, state) { SequentialScrollConnection(viewport, state) }
    DisposableEffect(viewport, state) {
        viewport.children.add(state)
        onDispose { viewport.children.remove(state) }
    }
    return Modifier
        .onGloballyPositioned { connection.coordinates = it }
        .nestedScroll(connection, connection.dispatcher)
        .observeScrollGesture(connection, onStart = connection::startGesture)
}

internal fun Modifier.observeScrollGesture(
    key: Any,
    onStart: () -> Unit,
    onFinish: () -> Unit = {}
): Modifier = pointerInput(key) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        onStart()
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            onFinish()
        }
    }
}

// Swipe deltas are in pointer coordinates: negative moves toward the end of the list.
private class ScrollGesture {
    var parent = false
        private set
    var started = false
        private set
    private var limit: Float? = null
    private var position = 0f
    private var revealTowardEnd: Boolean? = null

    val canFlingParent: Boolean get() = parent && limit == null

    fun start(canScroll: Boolean, direction: Float, clippedPixels: Float) {
        started = true
        parent = !canScroll
        limit = if (parent && clippedPixels > 0.5f) {
            if (direction < 0f) -clippedPixels else clippedPixels
        } else null
    }

    fun revealDelta(delta: Float, clippedEdge: (Boolean) -> Float): Float {
        val towardEnd = delta < 0f
        if (revealTowardEnd != towardEnd) {
            revealTowardEnd = towardEnd
            val clipped = clippedEdge(towardEnd)
            limit = if (towardEnd) -clipped else clipped
            position = 0f
        }
        return parentDelta(delta)
    }

    fun parentDelta(delta: Float): Float {
        val cap = limit ?: return delta
        return (position + delta).coerceIn(minOf(0f, cap), maxOf(0f, cap)) - position
    }

    fun consumedByParent(delta: Float) {
        position += delta
    }
}

private class SequentialScrollConnection(
    private val viewport: ScrollViewport,
    private val child: ScrollableState
) : NestedScrollConnection {
    val dispatcher = NestedScrollDispatcher()
    var coordinates: LayoutCoordinates? = null
    private var gesture: ScrollGesture? = null

    fun startGesture() {
        gesture = ScrollGesture()
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val current = gesture ?: return Offset.Zero
        val dy = available.y
        if (dy == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        if (!current.started) {
            val canScroll = if (dy < 0f) child.canScrollForward else child.canScrollBackward
            current.start(canScroll, dy, if (canScroll) 0f else clippedEdge(dy < 0f))
        }
        if (!current.parent) return Offset.Zero

        // Route only the part permitted for this gesture. Never send the remainder to the child.
        scrollParent(current, current.parentDelta(dy), source)
        return Offset(0f, dy)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val current = gesture
        val dy = available.y
        // The child's gesture can reveal a hidden edge, then it absorbs any further movement.
        if (current != null && current.started && !current.parent && dy != 0f) {
            val atEdge = if (dy < 0f) !child.canScrollForward else !child.canScrollBackward
            if (atEdge) scrollParent(current, current.revealDelta(dy, ::clippedEdge), source)
        }
        return Offset(0f, dy)
    }

    private fun scrollParent(current: ScrollGesture, delta: Float, source: NestedScrollSource) {
        if (delta == 0f) return
        val used = dispatcher.dispatchPostScroll(Offset.Zero, Offset(0f, delta), source)
        current.consumedByParent(used.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val current = gesture ?: return Velocity.Zero
        if (!current.parent) return Velocity.Zero
        // A gesture revealing a clipped edge must stop at that edge, including on release.
        if (current.canFlingParent) {
            dispatcher.dispatchPostFling(Velocity.Zero, Velocity(0f, available.y))
        }
        return Velocity(0f, available.y)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(0f, available.y)

    private fun clippedEdge(towardEnd: Boolean): Float {
        val parent = viewport.coordinates?.takeIf { it.isAttached } ?: return 0f
        val inner = coordinates?.takeIf { it.isAttached } ?: return 0f
        val bounds = parent.localBoundingBoxOf(inner, clipBounds = false)
        val layout = (child as? LazyListState)?.layoutInfo
        val edgeOffset = if (layout == null) null else if (towardEnd) {
            layout.visibleItemsInfo.lastOrNull { it.index == layout.totalItemsCount - 1 }
                ?.let { it.offset + it.size - layout.viewportStartOffset }
        } else {
            layout.visibleItemsInfo.firstOrNull { it.index == 0 }
                ?.let { it.offset - layout.viewportStartOffset }
        }
        return if (towardEnd) {
            (bounds.top + (edgeOffset?.toFloat() ?: bounds.height) - parent.size.height).coerceAtLeast(0f)
        } else {
            (-bounds.top - (edgeOffset?.toFloat() ?: 0f)).coerceAtLeast(0f)
        }
    }
}
