package com.winlator.cmod.ui.container

import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.settings.SettingArm64Translator
import com.winlator.cmod.ui.settings.arm64TranslatorChoiceId
import com.winlator.cmod.ui.settings.PresetKind
import com.winlator.cmod.ui.settings.SettingPresetChoice
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.contents.ContentFileImport
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.GpuProfile
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.ui.components.LocalSettingsPaneBounds
import com.winlator.cmod.ui.settings.BcnConfigurationSetting
import com.winlator.cmod.ui.settings.DriverOption
import com.winlator.cmod.ui.settings.EditorAdvancedCard
import com.winlator.cmod.ui.settings.VulkanExtensionsUsageHint
import com.winlator.cmod.ui.settings.DxvkConfigurationSetting
import com.winlator.cmod.ui.settings.GpuNameSetting
import com.winlator.cmod.ui.settings.SettingChoice
import com.winlator.cmod.ui.settings.VideoMemoryLimitSetting
import com.winlator.cmod.ui.settings.SettingInstallChoice
import com.winlator.cmod.ui.settings.RendererDriverChoice
import com.winlator.cmod.ui.settings.SettingText
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.DriverAndWrapperSettings
import com.winlator.cmod.ui.settings.fristOneRrGraphicsConfig
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.settings.SettingsCatalog
import com.winlator.cmod.ui.settings.SettingsDivider
import com.winlator.cmod.ui.settings.installAdrenoDriver
import com.winlator.cmod.ui.settings.installRuntimeComponent
import com.winlator.cmod.ui.settings.loadSettingsCatalog
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.writeConfig
import kotlinx.coroutines.launch

@Composable
internal fun ContainerRuntimePane(
    containerId: Int,
    section: String,
    settingsPaneBounds: Rect? = null
) {
    val context = LocalContext.current
    val container = remember(containerId) { ContainerManager(context).getContainerById(containerId) } ?: return
    val arm64 = remember(container.getWineVersion()) { container.getWineVersion().contains("arm64ec", true) }
    val screenEntries = remember { context.resources.getStringArray(R.array.screen_size_entries).toList() }
    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val fexPresets = remember { FEXCorePresetManager.getPresets(context).associate { it.id to it.name } }
    val boxPresets = remember { Box64PresetManager.getPresets("box64", context).associate { it.id to it.name } }

    var renderer by remember { mutableStateOf(if (container.isRendererNative()) "EGL" else "Vulkan") }
    var screen by remember { mutableStateOf(normalizeResolution(container.getScreenSize())) }
    var screenChoice by remember {
        mutableStateOf(screenEntries.firstOrNull { normalizeResolution(it).equals(screen, true) } ?: "Custom")
    }
    var graphics by remember {
        val saved = container.getGraphicsDriver()
        mutableStateOf(graphicsEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(saved, true) } ?: saved)
    }
    var graphicsConfig by remember { mutableStateOf(container.getGraphicsDriverConfig()) }
    var driverVersion by remember { mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { "System" }) }
    var vulkanVersion by remember { mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" }) }
    var maxDeviceMemory by remember { mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" }) }
    var graphicsPresentMode by remember { mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" }) }
    var syncFrame by remember { mutableStateOf(readConfig(graphicsConfig, "syncFrame", ';') == "1") }
    var disablePresentWait by remember { mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1") }
    var resourceType by remember { mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" }) }
    var gpuName by remember { mutableStateOf(readConfig(graphicsConfig, "gpuName", ';').ifBlank { "Device" }) }
    var blacklistedExtensions by remember { mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';')) }

    var presentMode by remember { mutableStateOf(container.getRendererPresentMode()) }
    var followsVulkan by remember {
        mutableStateOf(com.winlator.cmod.session.RendererDriver.follows(container, null, driverVersion))
    }
    var rendererDriverId by remember { mutableStateOf(container.getRendererDriverId()) }
    var filterMode by remember { mutableStateOf(container.getRendererFilterMode()) }
    var swapRB by remember { mutableStateOf(container.getRendererSwapRB()) }
    var audio by remember { mutableStateOf(StringUtils.parseIdentifier(container.getAudioDriver())) }

    var wrapper by remember { mutableStateOf(StringUtils.parseIdentifier(container.getDXWrapper())) }
    var wrapperConfig by remember { mutableStateOf(container.getDXWrapperConfig()) }
    val dxvkVersion = readConfig(wrapperConfig, "version", ',')
    val vkd3dVersion = readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { "None" }
    var ddrawWrapper by remember { mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "wined3d" }) }
    var csmt by remember { mutableStateOf(readConfig(wrapperConfig, "csmt", ',') != "0") }
    var strictShaderMath by remember { mutableStateOf(readConfig(wrapperConfig, "strict_shader_math", ',') == "1") }
    var offscreenMode by remember { mutableStateOf(readConfig(wrapperConfig, "OffscreenRenderingMode", ',').ifBlank { "fbo" }) }
    var wineRenderer by remember { mutableStateOf(readConfig(wrapperConfig, "renderer", ',').ifBlank { "vulkan" }) }
    var videoMemory by remember { mutableStateOf(readConfig(wrapperConfig, "videoMemorySize", ',').ifBlank { "2048" }) }

    var emulator by remember {
        mutableStateOf(if (arm64) arm64TranslatorChoiceId(container.emulator, container.wineVersion) else "Box64")
    }
    var fexVersion by remember { mutableStateOf(container.getFEXCoreVersion().orEmpty()) }
    var boxVersion by remember { mutableStateOf(container.getBox64Version().orEmpty()) }
    var fexPreset by remember { mutableStateOf(container.getFEXCorePreset()) }
    var crossPreset by remember { mutableStateOf(container.cross86Preset) }
    var boxPreset by remember { mutableStateOf(container.getBox64Preset()) }

    var revision by remember { mutableStateOf(0) }
    var installing by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()
    val catalog by produceState<SettingsCatalog?>(null, arm64, revision, dxvkVersion, vkd3dVersion,
        DriverSources.revision.intValue, ContentFileImport.revision.intValue) {
        // Saved data first (instant, offline), then refresh from the network in the background.
        value = loadSettingsCatalog(context, arm64, dxvkVersion, vkd3dVersion, fexVersion, boxVersion, driverVersion, allowNetwork = false)
        value = loadSettingsCatalog(context, arm64, dxvkVersion, vkd3dVersion, fexVersion, boxVersion, driverVersion)
    }

    fun syncRenderer(version: String) {
        if (!followsVulkan) return
        rendererDriverId = if (com.winlator.cmod.core.GPUInformation.isAdrenoGPU(context))
            com.winlator.cmod.session.RendererPolicy.select(true, rendererDriverId, version) else "system"
        container.setRendererDriverId(rendererDriverId)
        container.putExtra("rendererDriverFollowsVulkan", "1")
    }
    fun saveGraphics(key: String, value: String) {
        if (key == "version") syncRenderer(value)
        val updated = writeConfig(graphicsConfig, key, value, ';')
        graphicsConfig = updated
        container.setGraphicsDriverConfig(updated)
        container.saveData()
    }
    fun saveWrapper(key: String, value: String) {
        val updated = writeConfig(wrapperConfig, key, value, ',')
        wrapperConfig = updated
        container.setDXWrapperConfig(updated)
        container.saveData()
    }
    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installRuntimeComponent(context, type, version)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, version), Toast.LENGTH_SHORT).show()
            else { done(installed); revision++ }
        }
    }
    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installAdrenoDriver(context, option)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, option.label), Toast.LENGTH_SHORT).show()
            else { driverVersion = installed; saveGraphics("version", installed); revision++ }
        }
    }

    when (section) {
        ContainerOverviewComposeHost.SECTION_AUDIO -> SettingsCard {
            SettingChoice("Audio Driver", audioEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(audio, true) } ?: audio, audioEntries) {
                audio = StringUtils.parseIdentifier(it)
                container.setAudioDriver(audio)
                container.saveData()
            }
        }

        ContainerOverviewComposeHost.SECTION_VIDEO -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                SettingChoice("Renderer", renderer, listOf("Vulkan", "EGL")) {
                    renderer = it; container.setRendererNative(it == "EGL"); container.saveData()
                }
                when (renderer) {
                    "Vulkan" -> {
                        SettingsDivider()
                        SettingChoice("Vulkan Version", vulkanVersion, listOf("1.1", "1.2", "1.3")) {
                            vulkanVersion = it; saveGraphics("vulkanVersion", it)
                        }
                    }
                    "EGL" -> if (GPUInformation.isAdrenoGPU(context)) {
                        SettingsDivider()
                        SettingChoice("Graphics Driver", graphics, graphicsEntries) {
                            graphics = it; container.setGraphicsDriver(StringUtils.parseIdentifier(it)); container.saveData()
                        }
                    }
                }
                SettingsDivider()
                SettingChoice("Present Mode", presentMode, listOf("mailbox", "fifo")) {
                    presentMode = it; container.setRendererPresentMode(it); container.saveData()
                }
                catalog?.let { c ->
                    SettingsDivider()
                    RendererDriverChoice(rendererDriverId, driverVersion, followsVulkan, c) { id, follow ->
                        followsVulkan = follow
                        rendererDriverId = id
                        container.putExtra("rendererDriverFollowsVulkan", if (follow) "1" else "0")
                        container.setRendererDriverId(id)
                        container.saveData()
                    }
                }
                SettingsDivider()
                val filters = if (renderer == "EGL") listOf("Bilinear", "Nearest neighbor") else listOf("Bilinear", "Nearest neighbor", "Snapdragon Super Resolution", "AMD FidelityFX Super Resolution")
                SettingChoice("Texture Filter", filters.getOrElse(filterMode) { filters.first() }, filters) {
                    filterMode = filters.indexOf(it).coerceAtLeast(0); container.setRendererFilterMode(filterMode); container.saveData()
                }
                SettingsDivider()
                SettingToggle("Swap red/blue channels", swapRB) { swapRB = it; container.setRendererSwapRB(it); container.saveData() }
                CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                    BcnConfigurationSetting(
                        context,
                        graphicsConfig,
                        visible = GpuProfileManager.current(context) != GpuProfile.ADRENO
                    ) {
                        graphicsConfig = it
                        container.setGraphicsDriverConfig(it)
                        container.saveData()
                    }
                }
            }
            SettingsCard {
                SettingChoice("Screen Size", screenChoice, screenEntries) {
                    screenChoice = it
                    if (!it.equals("Custom", true)) {
                        screen = normalizeResolution(it); container.setScreenSize(screen); container.saveData()
                    }
                }
                if (screenChoice.equals("Custom", true)) {
                    SettingsDivider(); SettingText("Custom resolution", screen) {
                        screen = it
                        if (Regex("\\d{2,5}x\\d{2,5}", RegexOption.IGNORE_CASE).matches(it.trim())) {
                            container.setScreenSize(normalizeResolution(it)); container.saveData()
                        }
                    }
                }
            }
            SettingsCard {
                DriverAndWrapperSettings(
                    driver = driverVersion,
                    wrapper = readConfig(graphicsConfig, "wrapper", ';'),
                    bcnEmulation = readConfig(graphicsConfig, "bcnEmulation", ';'),
                    catalog = catalog,
                    installing = installing,
                    onInstallDriver = ::installDriver,
                    onDriverSelected = { driverVersion = it; saveGraphics("version", it) },
                    onWrapperSelected = { saveGraphics("wrapper", it) },
                    onPairSelected = { pair ->
                        driverVersion = pair.driver
                        syncRenderer(pair.driver)
                        graphicsConfig = fristOneRrGraphicsConfig(
                            writeConfig(graphicsConfig, "version", pair.driver, ';'), pair.wrapper,
                        )
                        container.setGraphicsDriverConfig(graphicsConfig)
                        container.saveData()
                    },
                )
                SettingsDivider()
                VideoMemoryLimitSetting(maxDeviceMemory) { maxDeviceMemory = it; saveGraphics("maxDeviceMemory", it) }
                SettingsDivider(); SettingChoice("Driver Present Mode", graphicsPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) { graphicsPresentMode = it; saveGraphics("presentMode", it) }
                SettingsDivider(); SettingToggle("Sync Frame", syncFrame) { syncFrame = it; saveGraphics("syncFrame", if (it) "1" else "0") }
                SettingsDivider(); SettingToggle("Disable Present Wait", disablePresentWait) { disablePresentWait = it; saveGraphics("disablePresentWait", if (it) "1" else "0") }
                SettingsDivider(); SettingChoice("Resource Type", resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) { resourceType = it; saveGraphics("resourceType", it) }
                SettingsDivider(); GpuNameSetting(gpuName, allowCustom = true) { gpuName = it; saveGraphics("gpuName", it) }
            }
            EditorAdvancedCard {
                SettingText("Blacklisted Extensions", blacklistedExtensions, 2) {
                    blacklistedExtensions = it
                    saveGraphics("blacklistedExtensions", it.replace(" ", ""))
                }
                VulkanExtensionsUsageHint()
            }
        }

        ContainerOverviewComposeHost.SECTION_COMPATIBILITY -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                val shownWrapper = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(wrapper, true) } ?: wrapper
                SettingChoice("DX Wrapper", shownWrapper, wrapperEntries) { wrapper = StringUtils.parseIdentifier(it); container.setDXWrapper(wrapper); container.saveData() }
                if (wrapper.contains("dxvk", true)) {
                    SettingsDivider()
                    CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                        DxvkConfigurationSetting(
                            wrapperConfig, dxvkVersion, vkd3dVersion, catalog, installing, ::installRuntime,
                            onApply = { updated ->
                                wrapperConfig = updated
                                container.setDXWrapperConfig(updated)
                                container.saveData()
                            },
                            useVersionRules = false
                        )
                    }
                    SettingsDivider(); SettingChoice("DDraw Wrapper", ddrawWrapper, listOf("wined3d", "cnc-ddraw", "dd7to9", "d7vk", "none")) { ddrawWrapper = it; saveWrapper("ddrawrapper", it) }
                } else {
                    SettingsDivider(); SettingToggle("CSMT", csmt) { csmt = it; saveWrapper("csmt", if (it) "3" else "0") }
                    SettingsDivider(); SettingToggle("Strict Shader Math", strictShaderMath) { strictShaderMath = it; saveWrapper("strict_shader_math", if (it) "1" else "0") }
                    SettingsDivider(); SettingChoice("Offscreen Rendering Mode", offscreenMode, listOf("fbo", "backbuffer")) { offscreenMode = it; saveWrapper("OffscreenRenderingMode", it) }
                    SettingsDivider(); SettingChoice("Wine Renderer", wineRenderer, listOf("vulkan", "gl")) { wineRenderer = it; saveWrapper("renderer", it) }
                    SettingsDivider(); SettingText("Video Memory", videoMemory) { videoMemory = it.filter(Char::isDigit).take(6); saveWrapper("videoMemorySize", videoMemory) }
                }
            }
            SettingsCard {
                Text(L10nDict.t("Runtime"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                SettingsDivider()
                if (arm64) {
                    SettingArm64Translator(container.wineVersion, emulator) {
                        emulator = it
                        container.setEmulator(if (it == "WOWBox64") "Box64" else it)
                        container.saveData()
                    }
                }
                if (arm64 && Cross86Runtime.selected(emulator)) {
                    SettingsDivider()
                    SettingPresetChoice(uiStr(R.string.l_cross86_preset), PresetKind.CROSS86, crossPreset,
                        "container-${container.id}", crossRevision = Cross86Runtime.revision(emulator)) {
                        crossPreset = it
                        container.cross86Preset = it
                        container.saveData()
                    }
                } else if (arm64) {
                    catalog?.let { c ->
                        SettingsDivider(); SettingInstallChoice("FEXCore Version", fexVersion, c.fex, installing, "FEXCore", { v -> installRuntime("FEXCore", v) { fexVersion = it; container.setFEXCoreVersion(it); container.saveData() } }) { fexVersion = it; container.setFEXCoreVersion(it); container.saveData() }
                    }
                    SettingsDivider(); SettingPresetChoice("FEXCore Preset", PresetKind.FEXCORE, fexPreset, "container-${container.id}") { fexPreset = it; container.setFEXCorePreset(it); container.saveData() }
                }
                if (!arm64 || emulator == "WOWBox64") {
                    catalog?.let { c ->
                        val versions = if (arm64) c.wow else c.box; val type = if (arm64) "WOWBox64" else "Box64"
                        SettingsDivider(); SettingInstallChoice("$type Version", boxVersion, versions, installing, type, { v -> installRuntime(type, v) { boxVersion = it; container.setBox64Version(it); container.saveData() } }) { boxVersion = it; container.setBox64Version(it); container.saveData() }
                    }
                    SettingsDivider(); SettingPresetChoice(if (arm64) "WOWBox64 Preset" else "Box64 Preset", PresetKind.BOX64, boxPreset, "container-${container.id}") { boxPreset = it; container.setBox64Preset(it); container.saveData() }
                }
            }
        }
    }
}
