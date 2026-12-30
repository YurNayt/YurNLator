package com.winlator.cmod.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.NavigationIconHighlightAlpha
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect

@Composable
internal fun SettingsBuildLine(version: String, flavor: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(4.dp, 14.dp).background(colors.primary, CircleShape))
        Text("YurNLator  $version", style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(
            listOf(colors.primary.copy(alpha = .38f), colors.outlineVariant.copy(alpha = .36f)))))
        Text(flavor, color = colors.primary, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun SettingsHomeSection(title: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), Modifier.semantics { heading() },
            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
            color = lerp(colors.onSurfaceVariant, colors.primary, .14f))
        HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant.copy(alpha = .65f))
    }
}

@Composable
internal fun SettingsHomeCard(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    badge: String? = null,
    error: Boolean = false,
    progress: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val shape = MaterialTheme.shapes.medium
    val highlight = if (selected) Modifier.semantics { this.selected = true } else Modifier
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().then(highlight).appearanceSurfaceEffect(shape), shape = shape,
        color = if (selected) lerp(colors.surface, accent, .14f) else colors.surface,
        border = appearanceBorder(BorderStroke(1.dp, if (selected) accent else colors.outlineVariant))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(lerp(colors.surfaceVariant, accent, .07f), MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(21.dp), tint = lerp(colors.onSurface, accent, .34f))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface, maxLines = if (LocalDensity.current.fontScale > 1.15f) 2 else 1,
                    overflow = TextOverflow.Ellipsis)
                if (progress != null) progress()
                else if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = if (error) colors.error else lerp(colors.onSurfaceVariant, colors.onSurface, .28f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!badge.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                SettingsBadge(badge)
            }
        }
    }
}

@Composable
internal fun SettingsBadge(
    value: String,
    modifier: Modifier = Modifier.widthIn(max = 136.dp),
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = accent.copy(alpha = NavigationIconHighlightAlpha),
        border = BorderStroke(1.dp, accent.copy(alpha = .22f))) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            leadingIcon?.invoke()
            Text(value, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun SettingSelection(
    label: String,
    value: String,
    forceBadge: Boolean = false,
    plain: Boolean = false
) {
    val compact = value.length * LocalDensity.current.fontScale <= 16 && '\n' !in value
    if (!plain && value.isNotBlank() && (forceBadge || compact)) {
        // Reserve room for the label. Long identifiers wrap inside the badge on the same row.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val limit = maxWidth * 0.56f
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                SettingsBadge(value, Modifier.widthIn(max = limit))
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
