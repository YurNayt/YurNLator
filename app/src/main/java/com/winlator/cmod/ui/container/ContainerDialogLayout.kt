package com.winlator.cmod.ui.container

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.theme.ThemedButton
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.windowFill
import com.winlator.cmod.ui.theme.windowShape
import com.winlator.cmod.ui.theme.windowWallpaper
import com.winlator.cmod.ui.uiStr

@Composable
internal fun ContainerActionDialog(
    onDismiss: () -> Unit,
    title: String,
    showCloseIcon: Boolean = true,
    details: @Composable (largeRail: Boolean) -> Unit,
    summary: @Composable BoxWithConstraintsScope.(largeRail: Boolean) -> Unit,
    actions: @Composable (Modifier, Modifier, Modifier) -> Unit
) {
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepDialogFullscreen()
        val bounds = Modifier.widthIn(max = if (landscape) 940.dp else 600.dp)
            .fillMaxWidth(if (landscape) .92f else .90f).fillMaxHeight(.80f)
        Surface(bounds, shape = windowShape(), color = windowFill(colors.surface)) {
            BoxWithConstraints(Modifier.fillMaxSize().windowWallpaper()) {
                val short = maxHeight < 320.dp
                val largeRail = landscape && maxHeight >= 284.dp && maxWidth >= 450.dp
                val inset = if (short) 14.dp else if (maxWidth < 480.dp) 18.dp else 24.dp
                val panel = colors.surfaceVariant.copy(alpha = .38f)
                val body: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier) {
                        Row(Modifier.fillMaxWidth().padding(start = inset, end = if (showCloseIcon) 6.dp else inset,
                            top = if (showCloseIcon) inset - 10.dp else inset),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold,
                                style = if (short) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (showCloseIcon) IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, uiStr(R.string.l_qm_close)) }
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(start = inset, end = inset, top = 8.dp, bottom = inset),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) { details(largeRail) }
                    }
                }
                if (landscape) {
                    val railWidth = (maxWidth * .315f).coerceIn(184.dp, 276.dp).coerceAtMost(maxWidth * .42f)
                    val gap = if (maxHeight < 240.dp) 4.dp else 10.dp
                    val reserved = if (largeRail) 48.dp + gap else 0.dp
                    val actionHeight = ((maxHeight - inset * 2 - gap * 2 - reserved) / 3).coerceIn(1.dp, 64.dp)
                    Row(Modifier.fillMaxSize()) {
                        body(Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider(color = colors.outlineVariant)
                        Column(Modifier.width(railWidth).fillMaxHeight().background(panel)
                            .padding(horizontal = if (railWidth < 210.dp) 10.dp else 16.dp, vertical = inset),
                            verticalArrangement = Arrangement.spacedBy(gap)) {
                            val button = Modifier.fillMaxWidth().heightIn(max = actionHeight)
                            actions(button, button, button)
                            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) { summary(this, largeRail) }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        body(Modifier.weight(1f).fillMaxWidth())
                        HorizontalDivider(color = colors.outlineVariant)
                        Row(Modifier.fillMaxWidth().background(panel).padding(horizontal = 10.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            actions(Modifier.weight(1f), Modifier.weight(1.1f), Modifier.weight(1.25f))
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
    val configuration = LocalConfiguration.current
    val narrow = configuration.screenWidthDp <= configuration.screenHeightDp && configuration.screenWidthDp < 540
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
