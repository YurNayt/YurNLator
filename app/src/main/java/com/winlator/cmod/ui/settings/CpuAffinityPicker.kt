package com.winlator.cmod.ui.settings

import androidx.compose.foundation.horizontalScroll
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.perf.CpuTopology
import com.winlator.cmod.perf.CpuTopology.CoreClass
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.components.GlossaryHelpIcon
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.selectionTileBorder
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType
import com.winlator.cmod.ui.uiStr

@Composable
internal fun CpuAffinitySelectors(
    cpu64: List<Boolean>,
    cpu32: List<Boolean>,
    on64Change: (List<Boolean>) -> Unit,
    on32Change: (List<Boolean>) -> Unit
) {
    val configuration = LocalConfiguration.current
    val twoColumns = configuration.smallestScreenWidthDp >= 600 ||
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val title64 = "Processor Affinity"
    val title32 = "Processor Affinity (32-bit apps)"
    if (twoColumns) {
        Row(Modifier.fillMaxWidth()) {
            CpuSelectorRow(
                title64, cpu64, Modifier.weight(1f),
                label = uiStr(R.string.affinity_64_bit), stackGroups = true, onChange = on64Change
            )
            CpuSelectorRow(
                title32, cpu32, Modifier.weight(1f),
                label = uiStr(R.string.affinity_32_bit), stackGroups = true, onChange = on32Change
            )
        }
    } else {
        CpuSelectorRow(title64, cpu64, onChange = on64Change)
        SettingsDivider()
        CpuSelectorRow(title32, cpu32, onChange = on32Change)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CpuSelectorRow(
    title: String,
    selected: List<Boolean>,
    modifier: Modifier = Modifier,
    label: String = L10nDict.t(title),
    stackGroups: Boolean = false,
    onChange: (List<Boolean>) -> Unit
) {
    val groups = rememberCoreGroups(selected.size)
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            GlossaryHelpIcon(title)
        }
        if (stackGroups) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { (type, indices) ->
                    CpuCoreGroup(type) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            indices.forEach { index -> CpuTile(index, selected, onChange) }
                        }
                    }
                }
            }
        } else {
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(groups.entries.toList(), key = { it.key.name }) { (type, indices) ->
                    CpuCoreGroup(type) { CpuCoreRows(indices, selected, onChange) }
                }
            }
        }
    }
}

@Composable
private fun CpuCoreGroup(type: CoreClass, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            uiStr(type.label()), Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        content()
    }
}

@Composable
internal fun CpuAffinitySheet(
    title: String,
    selected: List<Boolean>,
    onChange: (List<Boolean>) -> Unit,
    onDismiss: () -> Unit,
    onApply: (() -> Unit)? = null
) {
    val groups = rememberCoreGroups(selected.size)
    MotionSheet(onDismissRequest = onDismiss) { sheet ->
        Text(
            title, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 3, overflow = TextOverflow.Ellipsis
        )
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = 16.dp)
                .then(if (onApply == null) Modifier.navigationBarsPadding() else Modifier)
                .verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            groups.forEach { (type, indices) ->
                val typeName = uiStr(type.label())
                val groupState = when {
                    indices.all { selected[it] } -> ToggleableState.On
                    indices.any { selected[it] } -> ToggleableState.Indeterminate
                    else -> ToggleableState.Off
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(typeName, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleSmall)
                        TriStateCheckbox(
                            state = groupState,
                            onClick = {
                                val next = selected.toMutableList()
                                indices.forEach { next[it] = groupState != ToggleableState.On }
                                if (next.any { it }) onChange(next)
                            },
                            modifier = Modifier.height(32.dp).semantics { contentDescription = typeName }
                        )
                    }
                    CpuCoreRows(indices, selected, onChange, Modifier.horizontalScroll(rememberScrollState()))
                }
            }
        }
        if (onApply != null) {
            Row(
                Modifier.align(Alignment.End).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = sheet::close) { Text(uiStr(R.string.l_qm_cancel)) }
                TextButton(onClick = { onApply(); sheet.close() }) { Text(uiStr(R.string.l_qm_apply)) }
            }
        }
    }
}

@Composable
private fun CpuCoreRows(
    indices: List<Int>,
    selected: List<Boolean>,
    onChange: (List<Boolean>) -> Unit,
    modifier: Modifier = Modifier
) {
    val coresPerRow = (indices.size + 1) / 2
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        indices.chunked(coresPerRow.coerceAtLeast(2)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { index -> CpuTile(index, selected, onChange) }
            }
        }
    }
}

@Composable
private fun rememberCoreGroups(size: Int): Map<CoreClass, List<Int>> = remember(size) {
    val classes = CpuTopology.readCoreClasses()
    (0 until size).groupBy { classes.getOrElse(it) { CoreClass.UNKNOWN } }.toSortedMap()
}

@Composable
private fun CpuTile(index: Int, selected: List<Boolean>, onChange: (List<Boolean>) -> Unit) {
    val checked = selected[index]
    val colors = MaterialTheme.colorScheme
    val defaultLightAccent = WinlatorThemeManager.currentTheme() == WinlatorThemeType.WHITE &&
        WinlatorThemeManager.accent == 0 && WinlatorThemeManager.tint == 0
    val activeBackground = if (defaultLightAccent) Color.Black else colors.primary
    val activeForeground = if (defaultLightAccent) Color.White else colors.onPrimary
    Surface(
        onClick = {
            val next = selected.toMutableList().apply { this[index] = !checked }
            if (next.any { it }) onChange(next)
        },
        modifier = Modifier.appearanceSurfaceEffect(MaterialTheme.shapes.medium).semantics { this.selected = checked },
        shape = MaterialTheme.shapes.medium,
        color = if (checked) activeBackground else Color.Transparent,
        contentColor = if (checked) activeForeground else colors.onSurface,
        border = appearanceBorder(colors.selectionTileBorder(checked))
    ) {
        Text("CPU$index", Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal)
    }
}

private fun CoreClass.label(): Int = when (this) {
    CoreClass.EFFICIENCY -> R.string.affinity_efficiency
    CoreClass.PERFORMANCE -> R.string.affinity_performance
    CoreClass.PRIME -> R.string.affinity_prime
    CoreClass.UNKNOWN -> R.string.affinity_unknown
}
