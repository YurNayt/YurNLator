package com.winlator.cmod.ui.container

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.theme.ThemedButton
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.windowShape
import com.winlator.cmod.ui.theme.windowWallpaper

private val LocalCompactActions = staticCompositionLocalOf { false }

@Composable
internal fun ContainerActionDialog(
    onDismiss: () -> Unit,
    title: String,
    details: @Composable (largeRail: Boolean) -> Unit,
    summary: @Composable BoxWithConstraintsScope.(largeRail: Boolean) -> Unit,
    actions: @Composable (Modifier, Modifier, Modifier) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepDialogFullscreen()
        // The host ComponentDialog can retain its original configuration across rotation.
        // Measure the window before applying the dialog's own width and height caps.
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val layout = containerDialogSize(maxWidth.value, maxHeight.value)
            val landscape = layout.landscape
            val width = layout.width.dp
            val height = layout.height.dp
            val largeRail = layout.largeRail
            val short = height < 320.dp
            val inset = if (short) 14.dp else if (width < 480.dp) 18.dp else 24.dp
            Surface(Modifier.width(width).height(height), shape = windowShape(), color = windowFill(colors.surface)) {
                val panel = colors.surfaceVariant.copy(alpha = .38f)
                val body: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier) {
                        Text(title, Modifier.fillMaxWidth().padding(start = inset, end = inset, top = inset),
                            fontWeight = FontWeight.Bold,
                            style = if (short) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                            .padding(start = inset, end = inset, top = 8.dp, bottom = inset),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) { details(largeRail) }
                    }
                }
                if (landscape) {
                    val railWidth = layout.railWidth.dp
                    val gap = if (height < 240.dp) 4.dp else 10.dp
                    val reserved = if (largeRail) 48.dp + gap else 0.dp
                    val actionHeight = ((height - inset * 2 - gap * 2 - reserved) / 3).coerceIn(1.dp, 64.dp)
                    Row(Modifier.fillMaxSize().windowWallpaper()) {
                        body(Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider(color = colors.outlineVariant)
                        Column(Modifier.width(railWidth).fillMaxHeight().background(panel)
                            .padding(horizontal = if (railWidth < 176.dp) 8.dp else 12.dp, vertical = inset),
                            verticalArrangement = Arrangement.spacedBy(gap)) {
                            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) { summary(this, largeRail) }
                            val button = Modifier.fillMaxWidth().heightIn(max = actionHeight)
                            actions(button, button, button)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().windowWallpaper()) {
                        body(Modifier.weight(1f).fillMaxWidth())
                        HorizontalDivider(color = colors.outlineVariant)
                        Row(Modifier.fillMaxWidth().background(panel).padding(horizontal = 10.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CompositionLocalProvider(LocalCompactActions provides true) {
                                actions(Modifier.weight(1.3f), Modifier.weight(1.1f), Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

internal enum class ContainerActionStyle { PRIMARY, SECONDARY, TEXT }

@Composable
internal fun ContainerInfoAction(
    label: String,
    modifier: Modifier,
    style: ContainerActionStyle,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val narrow = LocalCompactActions.current
    val colors = MaterialTheme.colorScheme
    val buttonColors = when (style) {
        ContainerActionStyle.PRIMARY -> ButtonDefaults.buttonColors()
        ContainerActionStyle.SECONDARY -> ButtonDefaults.buttonColors(
            containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer)
        ContainerActionStyle.TEXT -> ButtonDefaults.textButtonColors()
    }
    ThemedButton(onClick = onClick, enabled = enabled, modifier = modifier, colors = buttonColors,
        contentPadding = PaddingValues(horizontal = if (narrow) 2.dp else 8.dp, vertical = 6.dp)) {
        if (icon != null && !narrow) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
            style = if (narrow) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
    }
}
