package com.winlator.cmod.ui.components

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
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = if (useAppearanceEffects) modifier.appearanceSurfaceEffect(shape) else modifier,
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
