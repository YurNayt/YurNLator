package com.winlator.cmod.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.settings.ExpandSettings

/** Small on/off tiles used for HUD metrics: the active tile uses the accent colour. */
@Composable
internal fun ToggleTiles(
    items: List<Pair<Int, String>>,
    perRow: Int = 3,
    modifier: Modifier = Modifier.padding(top = 14.dp),
    isOn: @Composable (Int) -> Boolean,
    onToggle: (Int, Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(perRow)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((idx, name) in row) {
                    val on = isOn(idx)
                    Surface(
                        onClick = { onToggle(idx, !on) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (on) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.45f),
                        border = appearanceBorder(scheme.selectionTileBorder(on)),
                        modifier = Modifier.weight(1f).height(46.dp).appearanceSurfaceEffect(MaterialTheme.shapes.medium)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                            Text(
                                name,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (on) scheme.onPrimary else scheme.onSurfaceVariant
                            )
                        }
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun CollapsibleHudMetricTiles(isOn: @Composable (Int) -> Boolean, onToggle: (Int, Boolean) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        onClick = { expanded = !expanded },
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.l_hud_settings), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(uiStr(R.string.l_hud_show_metrics), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium)
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
    }
    ExpandSettings(expanded) {
        ToggleTiles(
            items = listOf(
                0 to uiStr(R.string.l_hud_fps), 12 to uiStr(R.string.l_qm_battery_temp), 7 to uiStr(R.string.l_hud_ram),
                2 to uiStr(R.string.l_qm_gpu_load), 8 to uiStr(R.string.l_qm_gpu_clock), 9 to uiStr(R.string.l_qm_gpu_temp),
                3 to uiStr(R.string.l_qm_cpu_load), 10 to uiStr(R.string.l_qm_cpu_clock), 11 to uiStr(R.string.l_qm_cpu_temp),
                4 to uiStr(R.string.l_qm_power), 6 to uiStr(R.string.l_qm_renderer), 14 to uiStr(R.string.l_qm_gpu_name),
                13 to uiStr(R.string.l_hud_lows)
            ),
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 11.dp),
            isOn = isOn,
            onToggle = onToggle
        )
    }
}
