package com.winlator.cmod.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.Surface
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.theme.accentOutlineColor
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect

internal fun ColorScheme.selectionTileBorder(
    selected: Boolean,
    enabled: Boolean = true,
    onArtwork: Boolean = false
): BorderStroke {
    val color = when {
        !enabled -> onSurface.copy(alpha = .12f)
        onArtwork && selected -> Color(accentOutlineColor(Color.White.toArgb(), primary.toArgb()))
        onArtwork -> Color.White.copy(alpha = .35f)
        selected -> Color(accentOutlineColor(outlineVariant.toArgb(), primary.toArgb()))
        else -> outlineVariant.copy(alpha = .72f)
    }
    return BorderStroke(1.dp, color)
}

/** Keep the touch target outside both the drawn border and its shadow. */
@Composable
internal fun ChoiceSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color,
    contentColor: Color = contentColorFor(color),
    border: BorderStroke?,
    content: @Composable () -> Unit
) {
    val input = if (selected == null) Modifier.clickable(onClick = onClick)
        else Modifier.selectable(selected, onClick = onClick)
    Surface(
        modifier = modifier.minimumInteractiveComponentSize().appearanceSurfaceEffect(shape)
            .clip(shape).then(input),
        shape = shape,
        color = color,
        contentColor = contentColor,
        border = appearanceBorder(border),
        content = content
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    accentFill: Boolean = true,
    useAppearanceEffects: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val selectedContentColor = if (accentFill) scheme.onPrimaryContainer else scheme.onSurface
    val chip: @Composable (Modifier) -> Unit = { bounds ->
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            modifier = bounds,
            enabled = enabled,
            leadingIcon = leadingIcon,
            shape = shape,
            border = if (useAppearanceEffects) appearanceBorder(scheme.selectionTileBorder(selected, enabled)) else scheme.selectionTileBorder(selected, enabled),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = if (accentFill) scheme.primaryContainer else scheme.surfaceVariant,
                selectedLabelColor = selectedContentColor,
                selectedLeadingIconColor = selectedContentColor
            )
        )
    }
    if (useAppearanceEffects) {
        Box(modifier.minimumInteractiveComponentSize(), propagateMinConstraints = true) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                chip(Modifier.appearanceSurfaceEffect(shape))
            }
        }
    } else chip(modifier)
}

@Composable
internal fun ThemedChoiceChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    enabled: Boolean = true,
    accentFill: Boolean = true
) {
    SelectionFilterChip(
        selected = selected, onClick = onClick, label = label,
        enabled = enabled, accentFill = accentFill,
        shape = MaterialTheme.shapes.medium, useAppearanceEffects = true
    )
}
