package com.winlator.cmod.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

internal class ActionStyle(
    val shape: Shape,
    val border: BorderStroke?,
    private val appearance: WinlatorAppearance
) {
    fun decorate(modifier: Modifier): Modifier {
        if (!appearance.customButtons || !appearance.buttonShadowEnabled) return modifier
        return modifier.contourShadow(shape, Color(appearance.buttonShadowColor), appearance.buttonShadowIntensity / 100f)
    }
}

@Composable
internal fun actionStyle(
    shape: Shape = MaterialTheme.shapes.medium,
    border: BorderStroke? = null,
    enabled: Boolean = true
): ActionStyle {
    val a = WinlatorThemeManager.appearance
    if (!a.customButtons) return ActionStyle(shape, border, a)
    val color = if (a.buttonOutlineCustomColor) Color(a.buttonOutlineColor) else MaterialTheme.colorScheme.outline
    val stroke = if (a.buttonOutlineEnabled) BorderStroke(
        a.buttonOutlineWidth.dp, if (enabled) color else color.copy(alpha = color.alpha * .38f)
    ) else null
    return ActionStyle(appearanceShape(a.buttonRadius.dp), stroke, a)
}

@Composable
internal fun ThemedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    blockShadow: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val style = actionStyle(shape, border, enabled)
    val bounds = when {
        WinlatorThemeManager.appearance.customButtons -> style.decorate(modifier.heightIn(min = 48.dp))
        blockShadow -> modifier.appearanceSurfaceEffect(shape)
        else -> modifier
    }
    Button(onClick = onClick, modifier = bounds, enabled = enabled, shape = style.shape,
        colors = colors, border = style.border, contentPadding = contentPadding, content = content)
}

@Composable
internal fun ThemedOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    blockShadow: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    ThemedButton(onClick, modifier, enabled, shape, ButtonDefaults.outlinedButtonColors(),
        border, contentPadding, blockShadow, content)
}

@Composable
internal fun ThemedTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val style = actionStyle(shape, enabled = enabled)
    val bounds = if (WinlatorThemeManager.appearance.customButtons) style.decorate(modifier.heightIn(min = 48.dp)) else modifier
    androidx.compose.material3.TextButton(
        onClick = onClick, modifier = bounds, enabled = enabled, shape = style.shape,
        colors = colors, border = style.border, contentPadding = contentPadding, content = content
    )
}

@Composable
internal fun ThemedFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = androidx.compose.material3.FloatingActionButtonDefaults.containerColor,
    contentColor: Color = androidx.compose.material3.contentColorFor(containerColor),
    content: @Composable () -> Unit
) {
    if (!WinlatorThemeManager.appearance.customButtons) {
        androidx.compose.material3.FloatingActionButton(onClick, modifier, containerColor = containerColor,
            contentColor = contentColor, content = content)
        return
    }
    ActionIconSurface(
        onClick = onClick, modifier = modifier, size = 56.dp,
        color = containerColor, contentColor = contentColor, content = content
    )
}

@Composable
internal fun ThemedIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    if (!WinlatorThemeManager.appearance.customButtons) {
        androidx.compose.material3.IconButton(onClick = onClick, enabled = enabled, content = content)
        return
    }
    ActionIconSurface(
        onClick = onClick, enabled = enabled, size = 40.dp,
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f),
        content = content
    )
}

/** Reserve the touch target outside the shared shadow, border and fill bounds. */
@Composable
internal fun ActionIconSurface(
    onClick: () -> Unit,
    size: Dp,
    contentColor: Color,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = Color.Transparent,
    border: BorderStroke? = null,
    blockShadow: Boolean = false,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val style = actionStyle(shape, border, enabled)
    val bounds = modifier.minimumInteractiveComponentSize().size(size)
    val decorated = if (blockShadow && !WinlatorThemeManager.appearance.customButtons)
        bounds.appearanceSurfaceEffect(style.shape) else style.decorate(bounds)
    Surface(
        modifier = decorated.clip(style.shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        color = color, contentColor = contentColor, shape = style.shape, border = style.border
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
