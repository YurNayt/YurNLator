package com.winlator.cmod.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.GpuModelCatalog
import com.winlator.cmod.core.VideoMemoryLimit
import com.winlator.cmod.ui.components.ChoiceList
import com.winlator.cmod.ui.components.ChoiceOption
import com.winlator.cmod.ui.components.GlossaryHelpIcon
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.ThemedChoiceChip
import kotlin.math.roundToInt

@Composable
internal fun VideoMemoryLimitSetting(value: String, onChanged: (String) -> Unit) {
    val context = LocalContext.current
    val savedMiB = VideoMemoryLimit.parse(value, 0, Int.MAX_VALUE)
    var draft by remember(value) { mutableFloatStateOf(savedMiB.toFloat()) }
    val label = settingFieldLabel("Max Device Memory")
    val valueLabel = VideoMemoryLimit.valueLabel(context, draft.roundToInt())
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                valueLabel,
                style = MaterialTheme.typography.titleMedium
            )
            GlossaryHelpIcon("Max Device Memory")
        }
        Slider(
            value = draft.coerceIn(0f, VideoMemoryLimit.MAX_MIB.toFloat()),
            onValueChange = { draft = it },
            onValueChangeFinished = {
                val newMiB = draft.roundToInt()
                if (newMiB != savedMiB) onChanged(newMiB.toString())
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = valueLabel
            },
            valueRange = 0f..VideoMemoryLimit.MAX_MIB.toFloat(),
            steps = VideoMemoryLimit.LAST_STEP - 1
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (endpoint in listOf(0, VideoMemoryLimit.MAX_MIB)) {
                Text(
                    VideoMemoryLimit.sizeLabel(context, endpoint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun GpuNameSetting(selected: String, allowCustom: Boolean = false, onSelected: (String) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var editingCustom by remember { mutableStateOf(false) }
    SettingChoiceRow("GPU Name", selected) { open = true }
    if (allowCustom && editingCustom) {
        SettingText("GPU Name", selected, onChanged = onSelected)
    }
    if (open) {
        val catalog = remember(context) { GpuModelCatalog.load(context) }
        var vendor by remember { mutableStateOf(catalog.entries.firstOrNull { selected in it.value }?.key ?: catalog.keys.first()) }
        val listState = remember(vendor) { LazyListState() }
        val device = stringResource(R.string.l_lbl_device)
        val custom = stringResource(R.string.l_gpu_custom_name)
        val options = remember(catalog, vendor, device, custom, allowCustom) {
            buildList {
                add(ChoiceOption(GpuModelCatalog.DEVICE, device))
                if (allowCustom) add(ChoiceOption(CUSTOM_GPU_NAME, custom))
                catalog.getValue(vendor).forEach { add(ChoiceOption(it)) }
            }
        }
        MotionSheet(
            onDismissRequest = { open = false },
            swipeDismissAtTop = { !listState.canScrollBackward },
            header = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    Text(
                        settingFieldLabel("GPU Name"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        catalog.keys.forEach { name ->
                            ThemedChoiceChip(vendor == name, { vendor = name }, { Text(name) })
                        }
                    }
                }
            }
        ) { sheet ->
            ChoiceList(
                options = options,
                selected = selected,
                onPick = { option ->
                    editingCustom = option.value == CUSTOM_GPU_NAME
                    if (!editingCustom) onSelected(option.value)
                    sheet.close()
                },
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().navigationBarsPadding(),
                state = listState,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp)
            )
        }
    }
}

private const val CUSTOM_GPU_NAME = "__custom_gpu_name__"
