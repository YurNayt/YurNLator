package com.winlator.cmod.bench

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.L10nDict
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.ui.container.ResolutionSetting
import com.winlator.cmod.ui.settings.*
import com.winlator.cmod.ui.shortcut.ShortcutVulkanExtensionsV2
import com.winlator.cmod.ui.shortcut.SharpnessSliderV2
import com.winlator.cmod.ui.shortcut.shortcutComponentRowsV2
import com.winlator.cmod.ui.uiStr

/** The same controls as the editors, backed only by the selected benchmark series. */
@Composable
internal fun BenchAdvanced(
    c: Container, game: Shortcut?, synthetic: Boolean, driver: String?, dxvk: String?, vkd3d: String?,
    edits: Map<String, String>, changed: (BenchChanges) -> Unit
) {
    val context = LocalContext.current
    val base = remember(c, game, synthetic) { benchDefaults(c, game, synthetic) }
    fun value(key: String) = edits[key] ?: base[key].orEmpty()
    fun flag(key: String) = value(key) == "1"
    fun update(next: Map<String, String>) = changed(BenchChanges.from(base, BenchOptions.clean(next)))
    fun put(key: String, v: String) = update(edits + (key to v))
    fun toggle(key: String, v: Boolean) = put(key, if (v) "1" else "0")
    val graphics = value("graphicsDriverConfig")
    val dx = value("dxwrapperConfig")
    val overrides = value("wincomponents")
    fun gpu(key: String, default: String = "") = readConfig(graphics, key, ';').ifBlank { default }
    fun setGpu(key: String, v: String) = put("graphicsDriverConfig", writeConfig(graphics, key, v, ';'))
    val env = value("envVars")
    val renderer = if (flag("useDisplayX")) "DisplayX" else if (flag("rendererNative")) "EGL" else "Vulkan"

    Text(uiStr(R.string.bench_more_hint), style = MaterialTheme.typography.bodySmall)
    TextButton(enabled = edits.isNotEmpty(), onClick = { changed(BenchChanges()) }) { Text(uiStr(R.string.bench_more_reset)) }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Video", "GPU / DXVK", "CPU", "General", "Compatibility", "Environment Variables")
            .forEachIndexed { i, label ->
                com.winlator.cmod.ui.components.ThemedChoiceChip(selected = section == i, onClick = { section = i }, label = { Text(L10nDict.t(label)) })
            }
    }
    if (section == 0) SettingsCard {
        ResolutionSetting(value("screenSize")) { put("screenSize", it) }
        SettingToggle("Fullscreen", flag("fullscreenStretched")) { toggle("fullscreenStretched", it) }
        PreloadSetting(value("preload"), true) { put("preload", it) }
        SettingMappedChoice("Display backend", value("displayBackend"), linkedMapOf(
            "" to "Container default", "x11" to "X11", "xplus" to "X++", "wayland" to "Wayland (experimental)"
        )) { put("displayBackend", it) }
        SettingChoice("Renderer", renderer, listOf("Vulkan", "EGL", "DisplayX")) {
            update(edits + mapOf("rendererNative" to if (it == "EGL") "1" else "0",
                "useDisplayX" to if (it == "DisplayX") "1" else "0"))
        }
        if (renderer == "DisplayX") {
            SettingToggle("Bypass X11", flag("trueDisplayX")) { toggle("trueDisplayX", it) }
            SettingToggle("Performance mode", flag("displayXPerformanceMode")) { toggle("displayXPerformanceMode", it) }
            SettingToggle("Present at refresh rate", flag("displayXPresentAtRefreshRate")) { toggle("displayXPresentAtRefreshRate", it) }
        } else {
            val filters = listOf("Bilinear", "Nearest neighbor", "Snapdragon Super Resolution",
                "AMD FidelityFX Super Resolution", "Lanczos 2 (16-tap)").take(if (renderer == "EGL") 2 else 5)
            SettingMappedChoice("Texture Filter", value("rendererFilterMode"),
                filters.indices.associate { it.toString() to filters[it] }) { put("rendererFilterMode", it) }
        }
        if (renderer == "Vulkan") {
            SettingChoice("Vulkan Version", gpu("vulkanVersion", "1.3"), listOf("1.1", "1.2", "1.3")) { setGpu("vulkanVersion", it) }
            SettingChoice("Present Mode", value("rendererPresentMode"), listOf("fifo", "mailbox")) { put("rendererPresentMode", it) }
        }
        if (!synthetic) ColorOrderSetting(value("surfaceFormat")) { put("surfaceFormat", it) }
    }
    if (section == 1) SettingsCard {
        GpuNameSetting(gpu("gpuName", "Device")) { setGpu("gpuName", it) }
        VideoMemoryLimitSetting(gpu("maxDeviceMemory", "0")) { setGpu("maxDeviceMemory", it) }
        BcnConfigurationSetting(context, graphics, onApply = { put("graphicsDriverConfig", it) })
        if (GPUInformation.isAdrenoGPU(context)) {
            SettingChoice("Rendering Mode", turnipRenderingMode(env, c.envVars), turnipRenderingModes) {
                put("envVars", withTurnipRenderingMode(env, it, c.envVars))
            }
        }
        ShortcutVulkanExtensionsV2(context, driver ?: gpu("version", "System"), gpu("blacklistedExtensions")) {
            setGpu("blacklistedExtensions", it)
        }
        SettingChoice("Driver Present Mode", gpu("presentMode", "mailbox"), listOf("mailbox", "fifo", "immediate", "relaxed")) { setGpu("presentMode", it) }
        SettingToggle("Sync Frame", gpu("syncFrame") == "1") { setGpu("syncFrame", if (it) "1" else "0") }
        SettingToggle("Disable Present Wait", gpu("disablePresentWait") == "1") { setGpu("disablePresentWait", if (it) "1" else "0") }
        SettingChoice("Resource Type", gpu("resourceType", "auto"), listOf("auto", "dmabuf", "ahb", "opaque")) { setGpu("resourceType", it) }
        DxvkConfigurationSetting(dx, dxvk ?: readConfig(dx, "version", ','), vkd3d ?: readConfig(dx, "vkd3dVersion", ','),
            null, emptySet(), { _, _, _ -> }, { put("dxwrapperConfig", it) }, useVersionRules = false)
        SettingChoice("Sharpness Effect", value("sharpnessEffect"), listOf("None", "CAS", "DLS")) { put("sharpnessEffect", it) }
        SharpnessSliderV2("Sharpness Level", value("sharpnessLevel")) { put("sharpnessLevel", it) }
        SharpnessSliderV2("Sharpness Denoise", value("sharpnessDenoise")) { put("sharpnessDenoise", it) }
    }
    if (section == 2) SettingsCard {
        SettingToggle("Sync CPU Topology", flag("syncCpuTopology")) { toggle("syncCpuTopology", it) }
        if (GPUInformation.isAdrenoGPU(context)) {
            SettingToggle("Force SSBS (CPU speed fix, arm64ec)", flag("forceSsbs")) { toggle("forceSsbs", it) }
        }
        val cpu64 = value("cpuList")
        val cpu32 = value("cpuListWoW64")
        fun cores(raw: String): List<Boolean> {
            val ids = raw.split(',').map { it.trim() }.toSet()
            return List(Runtime.getRuntime().availableProcessors().coerceAtLeast(1)) { it.toString() in ids }
        }
        fun selected(list: List<Boolean>) = list.indices.filter { list[it] }.joinToString(",")
        CpuAffinitySelectors(cores(cpu64), cores(cpu32),
            { update(edits + mapOf("cpuList" to selected(it), "cpuListWoW64" to cpu32)) },
            { put("cpuListWoW64", selected(it)) })
        SettingMappedChoice("Startup Selection", value("startupSelection"),
            linkedMapOf("0" to "Normal (Load all services)", "1" to "Essential (Load only essential services)",
                "2" to "Aggressive (Stop services on startup)")) { put("startupSelection", it) }
        SettingSyncChoice(env) { put("envVars", it) }
    }
    if (section == 3) SettingsCard {
        val audio = context.resources.getStringArray(R.array.audio_driver_entries).toList()
        SettingMappedChoice("Audio Driver", value("audioDriver"),
            audio.associateBy { StringUtils.parseIdentifier(it) }) { put("audioDriver", it) }
        SettingChoice("Locale (LC_ALL)", localeDisplayValue(value("lc_all")),
            listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList()) {
            put("lc_all", normalizeLocaleValue(it))
        }
        if (!synthetic) {
            val editor = remember { LayoutEditorState() }
            ControlsLayoutSetting(editor, value("controlsProfile"), c.getExtra("controlsProfile", "3")) { put("controlsProfile", it) }
            LayoutEditorDialog(editor, { id, _ -> put("controlsProfile", id.toString()) }, {})
            SettingToggle("Disable Mouse", flag("disableMouse")) { toggle("disableMouse", it) }
            SettingToggle("Simulated Touchscreen", flag("simTouchScreen")) { toggle("simTouchScreen", it) }
        }
    }
    if (section == 3) SettingsCard {
        CodecsRows(value("builtinDecoder"), value("softwareDecoding"), true,
            { put("builtinDecoder", it) }, { put("softwareDecoding", it) })
    }
    if (section == 4) SettingsCard {
        shortcutComponentRowsV2.forEach { (key, label) ->
            SettingMappedChoice(label, readConfig(overrides, key, ',').ifBlank { "0" },
                linkedMapOf("0" to "Builtin (Wine)", "1" to "Native (Windows)")) {
                put("wincomponents", writeConfig(overrides, key, it, ','))
            }
        }
    }
    if (section == 5) EnvironmentVariablesEditor(env, onChanged = { put("envVars", it) })
}

private fun benchDefaults(c: Container, game: Shortcut?, synthetic: Boolean): Map<String, String> {
    fun extra(key: String, fallback: String = "") = game?.getExtra(key, fallback) ?: fallback
    fun bit(value: Boolean) = if (value) "1" else "0"
    val cpu = extra("cpuList", if (synthetic) Container.getFallbackCPUList() else c.getCPUList(true))
    return buildMap {
        put("screenSize", "1920x1080")
        put("graphicsDriverConfig", extra("graphicsDriverConfig").ifBlank { c.getGraphicsDriverConfig() })
        put("dxwrapperConfig", extra("dxwrapperConfig").ifBlank { c.getDXWrapperConfig() })
        put("wincomponents", extra("wincomponents", c.getWinComponents()))
        put("envVars", extra("envVars", c.getEnvVars()))
        put("cpuList", cpu)
        put("cpuListWoW64", extra("cpuListWoW64").ifBlank { cpu })
        put("rendererNative", extra("rendererNative", bit(c.isRendererNative())))
        put("fullscreenStretched", extra("fullscreenStretched", bit(c.isFullscreenStretched())))
        put("trueDisplayX", extra("trueDisplayX", bit(c.getTrueDisplayX())))
        put("displayXPerformanceMode", extra("displayXPerformanceMode", bit(c.getDisplayXPerformanceMode())))
        put("displayXPresentAtRefreshRate", extra("displayXPresentAtRefreshRate", bit(c.getDisplayXPresentAtRefreshRate())))
        put("rendererFilterMode", extra("rendererFilterMode", c.getRendererFilterMode().toString()))
        put("rendererPresentMode", extra("rendererPresentMode", c.getRendererPresentMode()))
        put("surfaceFormat", extra("surfaceFormat", c.getSurfaceFormat()))
        put("sharpnessEffect", extra("sharpnessEffect", "None"))
        put("sharpnessLevel", extra("sharpnessLevel", "100"))
        put("sharpnessDenoise", extra("sharpnessDenoise", "100"))
        put("syncCpuTopology", extra("syncCpuTopology", bit(synthetic || c.isSyncCpuTopology())))
        put("startupSelection", extra("startupSelection", c.getStartupSelection().toString()))
        put("audioDriver", extra("audioDriver", c.getAudioDriver()))
        put("lc_all", extra("lc_all", c.getLC_ALL()))
        for (key in listOf("useDisplayX", "forceSsbs", "disableMouse", "simTouchScreen")) put(key, extra(key, "0"))
        for (key in listOf("displayBackend", "preload", "controlsProfile", "builtinDecoder", "softwareDecoding")) {
            put(key, extra(key))
        }
    }
}
