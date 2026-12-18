package com.winlator.cmod.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect

@Composable
internal fun CategoryTile(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onArtwork: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    // Reserve the touch target outside the visible shape. Border and shadow share its bounds.
    Surface(
        modifier = modifier.minimumInteractiveComponentSize().appearanceSurfaceEffect(shape),
        shape = shape,
        color = when {
            onArtwork && selected -> Color.White.copy(alpha = .92f)
            onArtwork -> Color.Black.copy(alpha = .32f)
            selected -> colors.surfaceVariant
            else -> Color.Transparent
        },
        contentColor = when {
            onArtwork && selected -> Color(0xFF111215)
            onArtwork -> Color.White
            selected -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        border = appearanceBorder(colors.selectionTileBorder(selected, onArtwork = onArtwork))
    ) {
        val input = if (onClick == null) Modifier else Modifier.selectable(selected, role = Role.Tab, onClick = onClick)
        Box(input.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
