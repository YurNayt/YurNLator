package com.winlator.cmod.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind

private val ActionCardVerticalPadding = 8.dp

/** An action card at the top of the sheet ("Install from file", "Download …"). */
data class PickerAction(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val busy: Boolean = false,
    val onClick: () -> Unit
)

/** One choosable entry (an installed driver or wrapper). */
data class PickerOption(val id: String, val title: String, val subtitle: String?)

/**
 * Picker for drivers and wrappers, with action cards above the installed options.
 * The side panel leaves extra space around its header.
 */
@Composable
fun PickerSheet(
    title: String,
    subtitle: String,
    icon: ImageVector,
    actions: List<PickerAction>,
    options: List<PickerOption>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val listState = rememberLazyListState()
    MotionSheet(onDismissRequest = onDismiss, swipeDismissAtTop = { !listState.canScrollBackward }, header = {
        PickerSheetHeader(title, subtitle, icon)
    }) { _ ->
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(actions, key = { "action:" + it.title }) { action ->
                SheetCard(verticalPadding = ActionCardVerticalPadding, onClick = { if (!action.busy) action.onClick() }) {
                    if (action.busy) {
                        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        }
                    } else IconBox(action.icon, highlighted = false)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(action.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(action.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "installed-title") {
                Text(
                    "INSTALLED",
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(options, key = { "option:" + it.id }) { option ->
                val selected = option.id.equals(selectedId, ignoreCase = true)
                SheetCard(selected = selected, onClick = { onSelect(option.id) }) {
                    Icon(
                        if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(option.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!option.subtitle.isNullOrBlank()) {
                            Text(option.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PickerSheetHeader(title: String, subtitle: String, icon: ImageVector) {
    val verticalPadding = if (LocalSettingsPaneBounds.current != null) 16.dp else 0.dp
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBox(icon, highlighted = true)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                fontSize = 20.sp, lineHeight = 26.sp)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun SheetCard(
    selected: Boolean = false,
    verticalPadding: Dp = 14.dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.secondaryContainer else scheme.surface,
        border = appearanceBorder(scheme.selectionTileBorder(selected))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = verticalPadding), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
private fun IconBox(icon: ImageVector, highlighted: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(42.dp).background(
            if (highlighted) scheme.primary.copy(alpha = 0.15f) else scheme.surfaceVariant,
            RoundedCornerShape(10.dp)
        ),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = if (highlighted) scheme.primary else scheme.onSurface) }
}

/**
 * One entry of a [ChoiceSheet]. Not installed entries show "Download" and call onPick without closing.
 * Consecutive entries with the same [group] are shown as one row (the first entry) with an
 * arrow that reveals the others, e.g. one "Proton arm64ec" row with older builds inside.
 */
data class ChoiceOption(
    val value: String,
    val title: String = value,
    val subtitle: String? = null,
    val installed: Boolean = true,
    val busy: Boolean = false,
    val group: String? = null,
    /** DownloadTracker key: shows the progress bar with pause / cancel while [busy]. */
    val downloadKey: String? = null,
    val section: String? = null
)

/** Installed choices close the picker. Downloads use the same list and stay in the picker. */
@Composable
fun ChoiceSheet(
    title: String,
    options: List<ChoiceOption>,
    selected: String,
    onPick: (ChoiceOption) -> Unit,
    onDismiss: () -> Unit,
    actions: List<PickerAction> = emptyList(),
    header: (@Composable () -> Unit)? = null,
    compactOptions: Boolean = false,
    twoColumns: Boolean = false
) {
    val listState = rememberLazyListState()
    MotionSheet(onDismissRequest = onDismiss, swipeDismissAtTop = { !listState.canScrollBackward }, header = {
        if (header != null) header() else {
            Text(
                title,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }) { sheet ->
        ChoiceList(
            options = options,
            selected = selected,
            state = listState,
            onPick = { option ->
                onPick(option)
                if (option.installed) sheet.close()
            },
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
            actions = actions,
            compactOptions = compactOptions,
            twoColumns = twoColumns
        )
    }
}

@Composable
internal fun ChoiceList(
    options: List<ChoiceOption>,
    selected: String,
    onPick: (ChoiceOption) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    actions: List<PickerAction> = emptyList(),
    compactOptions: Boolean = false,
    twoColumns: Boolean = false,
    emptyMessage: String? = null,
    captionStyle: TextStyle? = null,
    optionBorder: BorderStroke? = null,
    pinnedHeader: (@Composable () -> Unit)? = null,
    rowHorizontalPadding: Dp = 0.dp
) {
    val scheme = MaterialTheme.colorScheme
    // Consecutive options of one group -> one block; ungrouped options are blocks of one.
    val blocks = remember(options) {
        val out = mutableListOf<List<ChoiceOption>>()
        for (o in options) {
            val last = out.lastOrNull()
            if (o.group != null && last != null && last.first().group == o.group) out[out.size - 1] = last + o
            else out += listOf(o)
        }
        out
    }
    // Groups start open when they hold the current choice (and it isn't their top row).
    var open by remember {
        mutableStateOf(
            blocks.filter { b -> b.size > 1 && b.drop(1).any { it.installed && it.value.equals(selected, ignoreCase = true) } }
                .mapNotNull { it.first().group }.toSet()
        )
    }
    val pick: (ChoiceOption) -> Unit = { if (!it.busy) onPick(it) }
    LazyColumn(
        modifier = modifier.then(sequentialScrollChild(state)).fillMaxWidth(),
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (pinnedHeader != null) stickyHeader(key = "choice-header") { _ -> pinnedHeader() }
        items(actions, key = { "choice-action:" + it.title }) { action ->
            Surface(
                onClick = { if (!action.busy) action.onClick() },
                modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
                shape = MaterialTheme.shapes.medium,
                color = scheme.surface,
                border = appearanceBorder(BorderStroke(1.dp, scheme.outlineVariant))
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = ActionCardVerticalPadding),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(42.dp).background(scheme.surfaceVariant, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (action.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Icon(action.icon, null, Modifier.size(26.dp), tint = scheme.onSurface)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(action.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Text(action.subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (actions.isNotEmpty()) {
            item(key = "choice-actions-spacing") { Spacer(Modifier.height(8.dp)) }
        }
        if (options.isEmpty() && emptyMessage != null) {
            item(key = "choice-empty") {
                Text(emptyMessage, style = captionStyle ?: MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = rowHorizontalPadding, vertical = 12.dp))
            }
        }
        if (twoColumns) {
            items(options.chunked(2), key = { "choice-row:" + it.first().value }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { option ->
                        ChoiceRow(
                            modifier = Modifier.weight(1f),
                            option = option,
                            selected = selected,
                            onClick = { pick(option) },
                            compact = compactOptions,
                            captionStyle = captionStyle,
                            border = optionBorder
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            return@LazyColumn
        }
        blocks.forEachIndexed { index, block ->
            val head = block.first()
            if (index > 0 && head.section != null && head.section != blocks[index - 1].first().section) {
                item(key = "separator:" + head.value) {
                    androidx.compose.material3.HorizontalDivider(
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = scheme.outlineVariant
                    )
                }
            }
            val rest = block.drop(1)
            val group = head.group
            val isOpen = group != null && group in open
            // Rows of a group fade in and the ones below slide down to make room, on the app's
            // expand motion (ease-out, 0.5 s); before, they just appeared.
            item(key = "choice:" + head.value) {
                ChoiceRow(
                    modifier = Modifier.animateItem(Motion.expand(), Motion.expand(), Motion.exitTween(MotionKind.EXPAND))
                        .padding(horizontal = rowHorizontalPadding),
                    option = head,
                    selected = selected,
                    compact = compactOptions,
                    captionStyle = captionStyle,
                    border = optionBorder,
                    more = rest.size,
                    moreInstalled = rest.count { it.installed },
                    expanded = isOpen,
                    onToggle = if (rest.isEmpty() || group == null) null else {
                        { open = if (isOpen) open - group else open + group }
                    },
                    onClick = { pick(head) }
                )
            }
            if (isOpen) items(rest, key = { "choice:" + it.value }) { option ->
                Box(
                    Modifier.animateItem(Motion.expand(), Motion.expand(), Motion.exitTween(MotionKind.EXPAND))
                        .padding(start = 18.dp + rowHorizontalPadding, end = rowHorizontalPadding)
                ) {
                    ChoiceRow(
                        option = option, selected = selected, compact = compactOptions,
                        onClick = { pick(option) }, captionStyle = captionStyle, border = optionBorder
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChoiceRow(
    modifier: Modifier = Modifier,
    option: ChoiceOption,
    selected: String,
    onClick: () -> Unit,
    compact: Boolean,
    captionStyle: TextStyle? = null,
    border: BorderStroke? = null,
    more: Int = 0,
    moreInstalled: Int = 0,
    expanded: Boolean = false,
    onToggle: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val labelStyle = captionStyle ?: if (compact) typography.labelSmall else typography.labelMedium
    val isSelected = option.installed && option.value.equals(selected, ignoreCase = true)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) scheme.secondaryContainer else scheme.surface,
        border = appearanceBorder(border ?: scheme.selectionTileBorder(isSelected))
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = if (onToggle != null) 2.dp else 12.dp,
                top = if (option.subtitle == null && more == 0) 11.dp else 8.dp,
                bottom = if (option.subtitle == null && more == 0) 11.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                option.busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                !option.installed -> Icon(Icons.Outlined.CloudDownload, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                else -> Icon(
                    if (isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    null, Modifier.size(20.dp),
                    tint = if (isSelected) scheme.primary else scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    option.title,
                    style = if (compact) typography.bodyMedium else typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (option.installed) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val tracked = option.busy && option.downloadKey != null &&
                    com.winlator.cmod.core.DownloadTracker.states[option.downloadKey] != null
                val sub = when {
                    tracked -> option.subtitle
                    option.busy -> "Downloading…"
                    !option.installed -> listOfNotNull(option.subtitle, "Download").joinToString(" · ")
                    else -> option.subtitle
                }
                if (!sub.isNullOrBlank()) {
                    Text(sub, style = labelStyle, color = scheme.onSurfaceVariant)
                }
                if (tracked) DownloadProgress(option.downloadKey, Modifier.padding(top = 4.dp))
                if (more > 0) {
                    val inside = if (moreInstalled > 0) " · $moreInstalled installed" else ""
                    Text(
                        com.winlator.cmod.core.VersionGroups.moreLabel(more) + inside,
                        style = labelStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary
                    )
                }
            }
            if (onToggle != null) {
                val turn by animateFloatAsState(if (expanded) 180f else 0f, Motion.expand(), label = "versions-arrow")
                IconButton(onClick = onToggle) {
                    Icon(
                        Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide versions" else "Show versions",
                        tint = scheme.primary,
                        modifier = Modifier.graphicsLayer { rotationZ = turn }
                    )
                }
            }
        }
    }
}
