package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import android.content.Context
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.MaliCompat
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.SequentialScrollColumn
import com.winlator.cmod.ui.components.rememberScrollViewport
import com.winlator.cmod.ui.components.selectionTileBorder
import com.winlator.cmod.ui.uiStr

internal val editorCategories = listOf("General", "Video", "Compatibility", "Input", "Advanced")

@Composable
internal fun rememberEditorLandscape(): Boolean {
    val root = LocalView.current.rootView
    val configuration = LocalConfiguration.current
    var windowLandscape by remember(root) { mutableStateOf<Boolean?>(null) }
    DisposableEffect(root) {
        fun update() {
            if (root.width > 0 && root.height > 0) windowLandscape = root.width > root.height
        }

        // A window can resize on resume before Compose receives its updated configuration.
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        root.addOnLayoutChangeListener(listener)
        update()
        onDispose { root.removeOnLayoutChangeListener(listener) }
    }
    return windowLandscape ?: (configuration.screenWidthDp > configuration.screenHeightDp)
}

@Composable
internal fun ColorOrderSetting(format: String, onChange: (String) -> Unit) {
    SettingMappedChoice(
        "Color order",
        format,
        linkedMapOf("auto" to "Auto", "rgba8" to "RGBA", "bgra8" to "BGRA"),
        inline = true,
        onSelectedId = onChange
    )
}

@Composable
internal fun EditorCategoryTile(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.surfaceVariant else Color.Transparent,
        border = appearanceBorder(colors.selectionTileBorder(selected)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).appearanceSurfaceEffect(MaterialTheme.shapes.medium)
    ) {
        Text(
            L10nDict.t(label),
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant
        )
    }
}

@Composable
internal fun EditorAdvancedCard(content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(uiStr(R.string.l_cov_advanced), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
        if (expanded) {
            SettingsDivider()
            content()
        }
    }
}

@Composable
internal fun BcnConfigurationSetting(
    context: Context,
    graphicsConfig: String,
    visible: Boolean = !GPUInformation.isAdrenoGPU(context),
    onApply: (String) -> Unit
) {
    if (!visible) return

    var open by remember { mutableStateOf(false) }
    SettingsDivider()
    Surface(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.l_lbl_bcn_emulation), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    uiStr(R.string.l_dx_configuration),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.Default.ExpandMore, contentDescription = null)
        }
    }
    if (!open) return

    var changes by remember { mutableStateOf(emptyMap<String, String>()) }
    val apply: () -> Unit = {
        val updated = applyBcnChanges(graphicsConfig, changes)
        if (updated != graphicsConfig) onApply(updated)
        open = false
    }
    val dismiss: () -> Unit = { open = false }
    val landscape = rememberEditorLandscape()
    val viewport = rememberScrollViewport()
    val scheme = MaterialTheme.colorScheme
    val border = if (scheme.surface.luminance() < scheme.onSurface.luminance()) {
        SegmentedButtonDefaults.borderStroke(SegmentedButtonDefaults.colors().activeBorderColor)
    } else null
    MotionSheet(
        onDismissRequest = dismiss,
        fillWindowWidth = true,
        showCloseButtonInSideSheet = false,
        swipeDismissAtTop = { viewport.isAtTop },
        header = {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    uiStr(R.string.l_ed_bcn_configuration),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (landscape) ConfigurationSheetActions(dismiss, apply)
            }
        }
    ) { _ ->
        Column(
            Modifier.fillMaxHeight().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SequentialScrollColumn(Modifier.weight(1f), viewport = viewport) {
                SettingsCard(border = border) {
                    BcnOptions(context, applyBcnChanges(graphicsConfig, changes), border) { key, value ->
                        changes = changes + (key to value)
                    }
                }
            }
            if (!landscape) ConfigurationSheetActions(dismiss, apply, modifier = Modifier.align(Alignment.End))
        }
    }
}

private fun applyBcnChanges(config: String, changes: Map<String, String>): String =
    changes.entries.fold(config) { current, (key, value) -> writeConfig(current, key, value, ';') }

@Composable
internal fun VulkanExtensionsUsageHint() {
    Text(
        uiStr(R.string.l_ed_vulkan_extensions_renderer_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
    )
}

@Composable
private fun BcnOptions(
    context: Context,
    graphicsConfig: String,
    border: BorderStroke?,
    onChange: (String, String) -> Unit
) {
    val emulation = readConfig(graphicsConfig, "bcnEmulation", ';').ifBlank { "auto" }
    val type = readConfig(graphicsConfig, "bcnEmulationType", ';').ifBlank { "compute" }
    val layer = readConfig(graphicsConfig, "bcnVersion", ';').ifBlank { "current" }
    val wrapper = readConfig(graphicsConfig, "wrapper", ';')
    val forcedLegacy = MaliCompat.forcesLegacyBcn(context, wrapper)
    SettingChoice(
        "BCN Emulation", emulation, listOf("none", "partial", "full", "auto"),
        inline = true,
        inlineOptionBorder = border
    ) { onChange("bcnEmulation", it) }
    SettingsDivider()
    SettingChoice(
        "BCN Emulation Type", type, listOf("software", "compute"),
        inline = true,
        inlineOptionBorder = border
    ) { onChange("bcnEmulationType", it) }
    if (type == "compute") {
        SettingsDivider()
        SettingChoice(
            "BCn layer (Winlator Mali)",
            if (forcedLegacy) "legacy" else layer,
            listOf("current", "legacy", "xclipse", "july13", "gseries"),
            supportingText = if (forcedLegacy) uiStr(R.string.l_ed_legacy_is_used_with_this_wrapper) else null,
            inline = true,
            inlineOptionBorder = border
        ) { onChange("bcnVersion", it) }
        if (forcedLegacy || layer == "legacy") {
            SettingsDivider()
            val transcode = readConfig(graphicsConfig, "bcnTranscode", ';').ifBlank { "astc" }
            SettingChoice(
                "BCn transcode to", transcode, listOf("astc", "etc2", "etc1"),
                inline = true,
                inlineOptionBorder = border
            ) { onChange("bcnTranscode", it) }
            SettingsDivider()
            val quality = readConfig(graphicsConfig, "bcnQuality", ';').ifBlank { "auto" }
            SettingChoice(
                "BCn quality", quality, listOf("auto", "fast", "balanced", "high"),
                inline = true,
                inlineOptionBorder = border
            ) { onChange("bcnQuality", it) }
        }
    }
    SettingsDivider()
    val cache = readConfig(graphicsConfig, "bcnEmulationCache", ';').ifBlank { "1" } == "1"
    SettingToggle("BCN Emulation Cache", cache) { onChange("bcnEmulationCache", if (it) "1" else "0") }
}

@Composable
internal fun WineD3dAdvancedSettings(wrapperConfig: String, onChange: (String, String) -> Unit) {
    val csmt = readConfig(wrapperConfig, "csmt", ',') != "0"
    val strictShaderMath = readConfig(wrapperConfig, "strict_shader_math", ',') == "1"
    val offscreenMode = readConfig(wrapperConfig, "OffscreenRenderingMode", ',').ifBlank { "fbo" }
    val wineRenderer = readConfig(wrapperConfig, "renderer", ',').ifBlank { "vulkan" }
    var videoMemory by remember { mutableStateOf(readConfig(wrapperConfig, "videoMemorySize", ',').ifBlank { "2048" }) }
    SettingsDivider()
    SettingToggle("CSMT", csmt) { onChange("csmt", if (it) "3" else "0") }
    SettingsDivider()
    SettingToggle("Strict Shader Math", strictShaderMath) { onChange("strict_shader_math", if (it) "1" else "0") }
    SettingsDivider()
    SettingChoice("Offscreen Rendering Mode", offscreenMode, listOf("fbo", "backbuffer")) { onChange("OffscreenRenderingMode", it) }
    SettingsDivider()
    SettingChoice("Wine Renderer", wineRenderer, listOf("vulkan", "gl")) { onChange("renderer", it) }
    SettingsDivider()
    SettingText("Video Memory", videoMemory) {
        videoMemory = it.filter(Char::isDigit).take(6)
        onChange("videoMemorySize", videoMemory)
    }
}
