package com.winlator.cmod.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.NavigationIconHighlightAlpha
import com.winlator.cmod.ui.theme.WinlatorThemeManager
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
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val appearance = WinlatorThemeManager.appearance(LocalContext.current)
    val shape = MaterialTheme.shapes.medium
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape), shape = shape,
        color = colors.surface, border = BorderStroke(if (appearance.outlineEnabled) appearance.outlineWidth.dp else 1.dp, if (appearance.outlineEnabled) androidx.compose.ui.graphics.Color(appearance.outlineColor) else colors.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(lerp(colors.surfaceVariant, accent, .07f), RoundedCornerShape(11.dp)),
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
                Surface(shape = CircleShape, color = accent.copy(alpha = NavigationIconHighlightAlpha),
                    border = BorderStroke(1.dp, accent.copy(alpha = .22f))) {
                    Text(badge, Modifier.widthIn(max = 102.dp).padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp),
                tint = colors.onSurfaceVariant)
        }
    }
}
