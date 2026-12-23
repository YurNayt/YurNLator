@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlator.cmod.ui.container

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import com.winlator.cmod.ui.theme.defaultActionShape
import androidx.compose.material3.TopAppBarDefaults
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.winlator.cmod.ui.components.LocalSettingsPaneBounds

import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.components.GlossaryButton
import com.winlator.cmod.ui.components.CollapsibleHudMetricTiles
import com.winlator.cmod.ui.settings.ExpandSettings
import com.winlator.cmod.session.MediaDecoder
import com.winlator.cmod.core.AvxMode
import com.winlator.cmod.ui.settings.AvxSetting
import com.winlator.cmod.ui.settings.SettingArm64Translator
import com.winlator.cmod.ui.settings.arm64TranslatorChoiceId
import com.winlator.cmod.ui.settings.BcnConfigurationSetting
import com.winlator.cmod.ui.settings.VulkanExtensionsUsageHint
import com.winlator.cmod.ui.settings.ColorOrderSetting
import com.winlator.cmod.ui.settings.EditorAdvancedCard
import com.winlator.cmod.ui.settings.EditorCategoryTile
import com.winlator.cmod.ui.settings.WineD3dAdvancedSettings
import com.winlator.cmod.ui.settings.editorCategories
import com.winlator.cmod.ui.settings.rememberEditorLandscape
import com.winlator.cmod.ui.settings.turnipRenderingMode
import com.winlator.cmod.ui.settings.turnipRenderingModes
import com.winlator.cmod.ui.settings.withTurnipRenderingMode
import com.winlator.cmod.ui.settings.CodecsCard
import com.winlator.cmod.ui.settings.AdrenoUpscalerConfig
import com.winlator.cmod.ui.settings.AdrenoUpscalerSetting
import com.winlator.cmod.ui.settings.RootSchedulerConfig
import com.winlator.cmod.ui.settings.RootSchedulerSetting
import com.winlator.cmod.core.Cross86Presets
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.RootThermalManager
import com.winlator.cmod.core.Fsr4NpuManager
import com.winlator.cmod.ui.shortcut.ShortcutDriveLettersEditorV2
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.winlator.cmod.ui.settings.PresetKind
import com.winlator.cmod.ui.settings.SettingSyncChoice
import com.winlator.cmod.ui.settings.SettingPresetChoice
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.contents.ContentFileImport
import com.winlator.cmod.core.GpuProfileManager

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.ContainerSettingsCopy
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.ImageUtils
import com.winlator.cmod.core.ProtonPackageManager
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineRegistryEditor
import com.winlator.cmod.core.WineThemeManager
import com.winlator.cmod.fexcore.FEXCorePreset
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.midi.MidiManager
import com.winlator.cmod.ui.settings.CpuAffinitySelectors
import com.winlator.cmod.ui.settings.DriverOption
import com.winlator.cmod.ui.settings.DxvkConfigurationSetting
import com.winlator.cmod.ui.settings.EnvironmentVariablesEditor
import com.winlator.cmod.ui.settings.GameFolderDllPreference
import com.winlator.cmod.ui.settings.GpuNameSetting
import com.winlator.cmod.ui.settings.SettingChoice
import com.winlator.cmod.ui.settings.VideoMemoryLimitSetting
import com.winlator.cmod.ui.settings.DriverSection
import com.winlator.cmod.ui.settings.DriverAndWrapperSettings
import com.winlator.cmod.ui.settings.fristOneRrGraphicsConfig
import com.winlator.cmod.ui.settings.SettingInstallChoice
import com.winlator.cmod.ui.settings.RendererDriverChoice
import com.winlator.cmod.ui.settings.SettingMappedChoice
import com.winlator.cmod.ui.settings.SettingText
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.SettingWineRuntimeChoice
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.settings.SettingsCatalog
import com.winlator.cmod.ui.settings.SettingsDivider
import com.winlator.cmod.ui.settings.WineRuntimeOption
import com.winlator.cmod.ui.settings.newContainerEnvironment
import com.winlator.cmod.ui.settings.envPut
import com.winlator.cmod.ui.settings.envValue
import com.winlator.cmod.ui.settings.fexDiskCacheDefault
import com.winlator.cmod.ui.settings.installAdrenoDriver
import com.winlator.cmod.ui.settings.installRuntimeComponent
import com.winlator.cmod.ui.settings.installWineRuntimeComponent
import com.winlator.cmod.ui.settings.isTurnipDriver
import com.winlator.cmod.ui.settings.loadSettingsCatalog
import com.winlator.cmod.ui.settings.loadWineRuntimeOptions
import com.winlator.cmod.ui.settings.localeDisplayValue
import com.winlator.cmod.ui.settings.normalizeLocaleValue
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.writeConfig
import com.winlator.cmod.winhandler.WinHandler
import com.winlator.cmod.ui.components.SelectionFilterChip
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale

private val containerComponentRowsV2 = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to "Visual C++ 2010"
)

private class ContainerEditorStateV2(
    context: Context,
    manager: ContainerManager,
    val editing: Container?,
    source: Container? = editing,
    initialName: String? = null
) {
    private val preferredDriver = GpuProfileManager.defaultGraphicsDriverVersion(context)

    var runtime by mutableStateOf(source?.wineVersion.orEmpty())
    var name by mutableStateOf(
        if (editing != null) editing.name
        else initialName
            ?: source?.let { manager.suggestCopyName(it.name) }
            ?: "Container-${manager.nextContainerId}"
    )
    var drives by mutableStateOf(source?.let { ContainerSettingsCopy.availableDrives(it.drives) } ?: Container.DEFAULT_DRIVES)
    var screen by mutableStateOf(source?.screenSize ?: Container.DEFAULT_SCREEN_SIZE)
    private val initialRootScheduler = RootSchedulerConfig.from(RootThermalManager.resolveConfig(context, source, null))
    private val savedRootSchedulerExtras = initialRootScheduler.extras().keys
        .mapNotNull { key -> source?.getExtra(key, null)?.let { key to it } }.toMap()
    var rootScheduler by mutableStateOf(initialRootScheduler)
    val rootSchedulerExtras: Map<String, String>
        get() {
            val initial = initialRootScheduler.extras()
            return savedRootSchedulerExtras + rootScheduler.extras().filter { (key, value) -> initial[key] != value }
        }
    var audio by mutableStateOf(source?.audioDriver ?: Container.DEFAULT_AUDIO_DRIVER)
    var oboeProfile by mutableStateOf(source?.getExtra("oboeProfile", "low") ?: "low")
    var oboeApi by mutableStateOf(source?.getExtra("oboeApi", "auto") ?: "auto")
    var oboeAdaptive by mutableStateOf((source?.getExtra("oboeAdaptive", "1") ?: "1") != "0")
    var oboeExclusive by mutableStateOf((source?.getExtra("oboeExclusive", "0") ?: "0") == "1")
    var hudMode by mutableIntStateOf(
        source?.getExtra("hudMode", if (source.isShowFPS) "1" else "0")?.toIntOrNull() ?: 0
    )
    var showFps by mutableStateOf(source?.getExtra("hud_show_fps", "true") != "false")
    var showCpu by mutableStateOf(source?.getExtra("hud_show_cpu", "true") != "false")
    var showGpu by mutableStateOf(source?.getExtra("hud_show_gpu", "true") != "false")
    var showBatt by mutableStateOf(source?.getExtra("hud_show_batt", "true") != "false")
    var showRam by mutableStateOf(source?.getExtra("hud_show_ram", "true") != "false")
    var showRenderer by mutableStateOf(source?.getExtra("hud_show_renderer", "true") != "false")
    var showGpuName by mutableStateOf(source?.getExtra("hud_show_gpu_name", "true") != "false")
    var showCpuTemp by mutableStateOf(source?.getExtra("hud_show_cpu_temp", "true") != "false")
    var showBatteryTemp by mutableStateOf(source?.getExtra("hud_show_battery_temp", "true") != "false")
    var showChargeState by mutableStateOf(source?.getExtra("hud_show_charge_state", "true") != "false")
    var showCpuClock by mutableStateOf(source?.getExtra("hud_show_cpu_clock", "true") != "false")
    var showGpuTemp by mutableStateOf(source?.getExtra("hud_show_gpu_temp", "true") != "false")
    var showGpuClock by mutableStateOf(source?.getExtra("hud_show_gpu_clock", "true") != "false")
    var showLows by mutableStateOf(source?.getExtra("hud_show_lows", "true") != "false")
    var locale by mutableStateOf(
        source?.getLC_ALL().orEmpty().ifBlank {
            if (source == null) {
                val system = Locale.getDefault()
                normalizeLocaleValue("${system.language}_${system.country}")
            } else ""
        }
    )
    var soundFont by mutableStateOf(source?.getMIDISoundFont().orEmpty())
    var fullscreen by mutableStateOf(source?.isFullscreenStretched ?: false)
    var desktopTheme by mutableStateOf(if (source?.desktopTheme.orEmpty().startsWith("LIGHT", true)) "Light" else "Dark")
    var desktopBackground by mutableStateOf(if (source?.desktopTheme.orEmpty().contains(",COLOR,", true)) "Solid Color" else "Image")
    var wallpaperStamp by mutableStateOf(
        WineThemeManager.getUserWallpaperFile(context).takeIf { it.isFile }?.lastModified() ?: 0L
    )
    var mouseWarp by mutableStateOf(source?.getExtra("mouseWarpOverride", "disable") ?: "disable")
    var decoder by mutableStateOf(source?.getExtra(MediaDecoder.KEY_BACKEND, MediaDecoder.BACKEND_GSTREAMER)?.ifBlank { MediaDecoder.BACKEND_GSTREAMER } ?: MediaDecoder.BACKEND_GSTREAMER)
    var softwareDecoding by mutableStateOf(source?.getExtra(MediaDecoder.KEY_SOFTWARE_DECODING, "0") == "1")

    var renderer by mutableStateOf(
        if (source?.isRendererNative == true) "EGL" else "Vulkan"
    )
    var rendererPresentMode by mutableStateOf(source?.rendererPresentMode ?: "fifo")
    /** "x11" / "wayland" (experimental, Bannerlator's compositor). */
    var shaderProfile by mutableStateOf(source?.getExtra("shaderProfile", "") ?: "")
    var preload by mutableStateOf(source?.getExtra("preload", "off") ?: "off")
    var displayBackend by mutableStateOf(source?.getExtra("displayBackend", "x11")?.ifBlank { "x11" } ?: "x11")
    var rendererDriver by mutableStateOf(source?.rendererDriverId ?: "system")
    var filterMode by mutableIntStateOf(source?.rendererFilterMode ?: 0)
    var upscalerPower by mutableStateOf(Fsr4NpuManager.resolvePower(source, null))
    var upscalerNpuSync by mutableStateOf(Fsr4NpuManager.resolveNpuSync(source, null))
    var upscalerMode by mutableStateOf(source?.getExtra("fsr4NpuMode", com.winlator.cmod.core.Fsr4NpuManager.MODE_OFF) ?: com.winlator.cmod.core.Fsr4NpuManager.MODE_OFF)
    var upscalerBackend by mutableStateOf(source?.getExtra("fsr4NpuEngine", com.winlator.cmod.core.Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU) ?: com.winlator.cmod.core.Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU)
    var upscalerSharpness by mutableIntStateOf(source?.getExtra("fsr4Sharpness", "55")?.toIntOrNull() ?: 55)
    var useDisplayX by mutableStateOf(source?.getUseDisplayX() ?: false)
    var surfaceFormat by mutableStateOf(source?.getSurfaceFormat() ?: "auto")
    var trueDisplayX by mutableStateOf(source?.getTrueDisplayX() ?: false)
    var displayXPerformanceMode by mutableStateOf(source?.getDisplayXPerformanceMode() ?: true)
    var displayXPresentAtRefreshRate by mutableStateOf(source?.getDisplayXPresentAtRefreshRate() ?: true)

    var graphicsDriver by mutableStateOf(
        source?.graphicsDriver ?: if (com.winlator.cmod.core.OpenGLDriverDefaults.isTurnipDriver(preferredDriver)) {
            "freedreno"
        } else Container.DEFAULT_GRAPHICS_DRIVER
    )
    var graphicsConfig by mutableStateOf(
        (source?.graphicsDriverConfig ?: GpuProfileManager.defaultGraphicsDriverConfig(context)).let { original ->
            if (readConfig(original, "version", ';').isBlank()) writeConfig(original, "version", preferredDriver, ';') else original
        }
    )
    var driverVersion by mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { preferredDriver })
    var rendererDriverFollowsVulkan by mutableStateOf(
        source?.getExtra("rendererDriverFollowsVulkan")?.let { it == "1" }
            ?: (source == null || source.rendererDriverId == "system" || source.rendererDriverId.equals(driverVersion, true))
    )
    var blacklistedExtensions by mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';'))
    var vulkanVersion by mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" })
    var gpuName by mutableStateOf(readConfig(graphicsConfig, "gpuName", ';').ifBlank { "Device" })
    var maxMemory by mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" })
    var driverPresentMode by mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" })
    var syncFrame by mutableStateOf(readConfig(graphicsConfig, "syncFrame", ';') == "1")
    var disablePresentWait by mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1")
    var resourceType by mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" })

    var wrapper by mutableStateOf(source?.dxWrapper ?: Container.DEFAULT_DXWRAPPER)
    var wrapperConfig by mutableStateOf(source?.dxWrapperConfig ?: Container.DEFAULT_DXWRAPPERCONFIG)
    val dxvkVersion get() = readConfig(wrapperConfig, "version", ',').ifBlank { DefaultVersion.DXVK }
    val vkd3dVersion get() = readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D }
    var ddrawWrapper by mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "none" })

    var emulator by mutableStateOf(source?.emulator ?: "FEXCore")
    var fexVersion by mutableStateOf(source?.fexCoreVersion ?: DefaultVersion.FEXCORE)
    var boxVersion by mutableStateOf(source?.box64Version ?: DefaultVersion.BOX64)
    var fexAvx by mutableStateOf(source?.getExtra(AvxMode.FEX, AvxMode.AUTO) ?: AvxMode.AUTO)
    var crossAvx by mutableStateOf(source?.getExtra(AvxMode.CROSS, AvxMode.AUTO) ?: AvxMode.AUTO)
    var fexPreset by mutableStateOf(source?.fexCorePreset ?: FEXCorePreset.INTERMEDIATE)
    var crossPreset by mutableStateOf(source?.cross86Preset ?: Cross86Presets.forNewContainer(context))
    val crossScope = "container-${editing?.id ?: java.util.UUID.randomUUID()}"
    var boxPreset by mutableStateOf(source?.box64Preset ?: Box64Preset.COMPATIBILITY)

    var exclusive by mutableStateOf(source?.isExclusiveXInput ?: true)
    var xinput by mutableStateOf(source?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()) != 0 } ?: true)
    var dinput by mutableStateOf(source?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()) != 0 } ?: false)
    val layoutEditor = com.winlator.cmod.ui.settings.LayoutEditorState()
    var controlsProfile by mutableStateOf(source?.getExtra("controlsProfile", "3")?.ifBlank { "3" } ?: "3")

    /** GamepadApi container choice: "" auto, "xinput", "both" (sets the old switches above). */
    var padApi by mutableStateOf(source?.let { com.winlator.cmod.session.GamepadApi.containerChoice(it) } ?: "")
    var pcSpeed by mutableStateOf(source?.let { com.winlator.cmod.inputcontrols.PcInput.containerSpeed(it) }
        ?: com.winlator.cmod.inputcontrols.PcInput.DEFAULT_SPEED)
    fun choosePadApi(v: String) {
        padApi = v
        val both = v == com.winlator.cmod.session.GamepadApi.BOTH
        exclusive = !both; xinput = true; dinput = both
    }
    var syncCpu by mutableStateOf(source?.isSyncCpuTopology ?: false)
    /** Force SSBS (arm64ec Proton): on unless turned off. */
    var forceSsbs by mutableStateOf(source?.getExtra("forceSsbs", "1") != "0")
    var mangoPreload by mutableStateOf(source?.getExtra("mangohudPreload", "0") == "1")

    private val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val cpu64 = mutableStateListOf<Boolean>().apply {
        val set = source?.getCPUList(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }
    val cpu32 = mutableStateListOf<Boolean>().apply {
        val set = source?.getCPUListWoW64(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }

    var runAsAdmin by mutableStateOf(source?.let { com.winlator.cmod.session.AdminRun.containerOn(it) } ?: true)
    var startup by mutableIntStateOf(source?.startupSelection?.toInt() ?: Container.STARTUP_SELECTION_ESSENTIAL.toInt())
    var openGlDefaultInitialized by mutableStateOf(
        if (editing == null && source != null) true else (source?.getExtra("openGlDefaultInitialized", "0") ?: "0") == "1"
    )
    private val initialEnvVars = source?.envVars ?: newContainerEnvironment(GpuProfileManager.defaultEnvVars(context))
    private val shouldAddMesaGlOverride = graphicsDriver.equals("freedreno", true) &&
        envValue(initialEnvVars, "MESA_GL_VERSION_OVERRIDE").isNullOrBlank()
    var autoMesaGlVersionOverride by mutableStateOf(
        (source?.getExtra("autoMesaGlVersionOverride", "0") ?: "0") == "1" || shouldAddMesaGlOverride
    )
    var envVars by mutableStateOf(
        if (shouldAddMesaGlOverride) envPut(initialEnvVars, "MESA_GL_VERSION_OVERRIDE", "3.3") else initialEnvVars
    )
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseContainerComponentsV2(source?.winComponents ?: Container.DEFAULT_WINCOMPONENTS))
    }

    fun graphics(key: String, value: String) {
        graphicsConfig = writeConfig(graphicsConfig, key, value, ';')
        if (key == "blacklistedExtensions") blacklistedExtensions = value
    }

    fun selectVulkanDriver(value: String, rendererDriverIds: Set<String>, pairedWrapper: String? = null) {
        if (rendererDriverFollowsVulkan) {
            rendererDriverIds.firstOrNull { it.equals(value, true) }?.let { rendererDriver = it }
        }
        driverVersion = value
        if (pairedWrapper == null) graphics("version", value)
        else {
            val paired = fristOneRrGraphicsConfig(writeConfig(graphicsConfig, "version", value, ';'), pairedWrapper)
            graphicsConfig = paired
        }
    }

    fun syncRendererDriver(rendererDriverIds: Set<String>) {
        if (rendererDriverFollowsVulkan) {
            rendererDriverIds.firstOrNull { it.equals(driverVersion, true) }?.let { rendererDriver = it }
        }
    }

    fun selectGraphicsDriver(value: String) {
        graphicsDriver = value
        if (value.equals("freedreno", true)) {
            if (envValue(envVars, "MESA_GL_VERSION_OVERRIDE").isNullOrBlank()) {
                envVars = envPut(envVars, "MESA_GL_VERSION_OVERRIDE", "3.3")
                autoMesaGlVersionOverride = true
            }
        } else if (autoMesaGlVersionOverride) {
            if (envValue(envVars, "MESA_GL_VERSION_OVERRIDE") == "3.3") {
                envVars = envPut(envVars, "MESA_GL_VERSION_OVERRIDE", null)
            }
            autoMesaGlVersionOverride = false
        }
    }

    fun setEnvironment(value: String) {
        if (autoMesaGlVersionOverride && envValue(value, "MESA_GL_VERSION_OVERRIDE") != "3.3") {
            autoMesaGlVersionOverride = false
        }
        envVars = value
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
    }

    fun fingerprint(): String = listOf(
        name, screen, audio, oboeProfile, oboeApi, oboeAdaptive, oboeExclusive, hudMode, showFps, showCpu, showGpu, showBatt, showRam, showRenderer, showGpuName, showCpuTemp, showBatteryTemp, showChargeState, showCpuClock, showGpuTemp, showGpuClock, showLows, locale, soundFont,
        fullscreen, desktopTheme, desktopBackground, wallpaperStamp, mouseWarp, rootScheduler, upscalerPower, upscalerNpuSync,
        renderer, rendererPresentMode, rendererDriver, rendererDriverFollowsVulkan, filterMode, upscalerMode, upscalerBackend, upscalerSharpness, useDisplayX, surfaceFormat, trueDisplayX, displayBackend, preload, shaderProfile,
        displayXPerformanceMode, displayXPresentAtRefreshRate, graphicsDriver, graphicsConfig,
        wrapper, wrapperConfig, emulator, fexVersion, boxVersion, fexPreset, crossPreset, fexAvx, crossAvx, boxPreset, exclusive, xinput, dinput, padApi, controlsProfile, runAsAdmin,
        syncCpu, forceSsbs, mangoPreload, startup, openGlDefaultInitialized, autoMesaGlVersionOverride, envVars,
        cpu64.joinToString(), cpu32.joinToString(), components.entries.sortedBy { it.key }.joinToString()
    ).joinToString("|")
}

@Composable
internal fun ContainerEditorV2(
    manager: ContainerManager,
    contents: ContentsManager,
    editId: Int?,
    copyFromId: Int?,
    initialName: String? = null,
    copyDraft: String? = null,
    onBack: () -> Unit,
    onCopyEditBack: (String, String) -> Unit,
    onCopyCreate: (String, String) -> Unit,
    onCreated: () -> Unit
) {
    val context = LocalContext.current
    val editing = remember(editId) { editId?.let(manager::getContainerById) }
    val copySource = remember(copyFromId) { copyFromId?.let(manager::getContainerById) }
    if (copyFromId != null && copySource == null) {
        LaunchedEffect(copyFromId) {
            Toast.makeText(context, uiStr(R.string.l_cs_container_config_unavailable), Toast.LENGTH_LONG).show()
            onBack()
        }
        return
    }
    val state = remember(editing?.id, copySource?.id, initialName, copyDraft) {
        val initialSettings = if (copySource != null && copyDraft != null) {
            Container(copySource.id, manager).apply { loadData(JSONObject(copyDraft)) }
        } else copySource ?: editing
        ContainerEditorStateV2(context, manager, editing, initialSettings, initialName)
    }
    val scope = rememberCoroutineScope()

    var category by remember { mutableStateOf("General") }
    val categories = editorCategories
    val landscape = rememberEditorLandscape()
    var settingsPaneBounds by remember(landscape) { mutableStateOf<Rect?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var installing by remember { mutableStateOf<Set<String>>(emptySet()) }
    var creating by remember { mutableStateOf(false) }
    var nameConflict by remember { mutableStateOf(false) }
    var nameValidationRevision by remember { mutableIntStateOf(0) }
    val requestedContainerName = state.name.trim().ifBlank { "Container-${manager.nextContainerId}" }
    val taken = if (editing == null) rememberContainerNameTaken(manager, requestedContainerName, nameValidationRevision) else false
    val containerNameTaken = nameConflict || taken == true

    fun changeContainerName(value: String) {
        state.name = value
        nameConflict = false
        nameValidationRevision++
    }

    val runtimeOptions by produceState<List<WineRuntimeOption>>(emptyList(), revision) {
        // Saved data first (instant, offline), then refresh from the network in the background.
        value = loadWineRuntimeOptions(context, allowNetwork = false)
        value = loadWineRuntimeOptions(context)
    }
    LaunchedEffect(editing?.id, state.driverVersion) {
        if (!state.openGlDefaultInitialized) {
            if (isTurnipDriver(state.driverVersion)) state.selectGraphicsDriver("freedreno")
            state.openGlDefaultInitialized = true
        }
    }

    val selectedRuntimeLabel = runtimeOptions.firstOrNull { it.id == state.runtime }?.label.orEmpty()
    val arm64 = selectedRuntimeLabel.contains("arm64ec", true) || runCatching {
        state.runtime.isNotBlank() && WineInfo.fromIdentifier(context, contents, state.runtime).isArm64EC
    }.getOrDefault(false)

    LaunchedEffect(arm64, editing?.id, copySource?.id) {
        if (editing == null && copySource == null) {
            if (arm64) {
                if (state.emulator == "Box64") state.emulator = "FEXCore"
                if (state.boxVersion == DefaultVersion.BOX64) state.boxVersion = DefaultVersion.WOWBOX64
            } else {
                state.emulator = "Box64"
                if (state.boxVersion == DefaultVersion.WOWBOX64) state.boxVersion = DefaultVersion.BOX64
            }
        }
    }

    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val localeEntries = remember { listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList() }
    val soundFonts = remember(revision) { loadContainerSoundFontsV2(context) }
    val fexPresets = remember { FEXCorePresetManager.getPresets(context).associate { it.id to it.name } }
    val boxPresets = remember { Box64PresetManager.getPresets("box64", context).associate { it.id to it.name } }

    val catalog by produceState<SettingsCatalog?>(null, arm64, revision, state.dxvkVersion, state.vkd3dVersion, state.driverVersion, DriverSources.revision.intValue, ContentFileImport.revision.intValue) {
        // Saved data first (instant, offline), then refresh from the network in the background.
        value = loadSettingsCatalog(
            context, arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion,
            allowNetwork = false
        )
        value = loadSettingsCatalog(
            context, arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        )
    }
    LaunchedEffect(catalog?.rendererDrivers, state.driverVersion) {
        state.syncRendererDriver(catalog?.rendererDrivers?.keys.orEmpty())
    }

    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installRuntimeComponent(context, type, version)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, version), Toast.LENGTH_SHORT).show()
            else {
                done(installed)
                revision++
            }
        }
    }

    fun installWine(option: WineRuntimeOption) {
        val key = "wine:${option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installedId = installWineRuntimeComponent(context, option)
            installing = installing - key
            if (installedId == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, option.label), Toast.LENGTH_LONG).show()
            else {
                state.runtime = installedId
                contents.syncContents()
                revision++
            }
        }
    }

    // New container templates: "setup" = a container for installing games from setup / repacks.
    var template by remember { mutableStateOf("normal") }
    fun applySetupTemplate() {
        template = "setup"
        if (state.name.isBlank() || state.name.startsWith("Container-")) state.name = uiStr(R.string.l_tpl_setup_name)
        // FEXCore with its Compatibility translation preset.
        state.emulator = "FEXCore"
        state.fexPreset = com.winlator.cmod.fexcore.FEXCorePreset.COMPATIBILITY
    }

    LaunchedEffect(editing?.id, runtimeOptions, revision) {
        if (editing != null || state.runtime.isNotBlank()) return@LaunchedEffect
        val proton11 = runtimeOptions.firstOrNull { it.id.equals(ProtonPackageManager.DEFAULT_IDENTIFIER, true) }
            ?: run {
                state.runtime = runtimeOptions.firstOrNull { it.installed }?.id.orEmpty()
                return@LaunchedEffect
            }
        if (proton11.installed) state.runtime = proton11.id else installWine(proton11)
    }

    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installAdrenoDriver(context, option)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, option.label), Toast.LENGTH_SHORT).show()
            else {
                state.selectVulkanDriver(installed, catalog?.rendererDrivers?.keys.orEmpty())
                revision++
            }
        }
    }

    fun applyMouseWarp(container: Container) {
        runCatching {
            WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { registry ->
                registry.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", state.mouseWarp)
            }
        }
    }

    fun saveExisting(container: Container) {
        container.setName(state.name.trim().ifBlank { container.name })
        container.setScreenSize(normalizeResolution(state.screen))
        container.setEnvVars(state.envVars)
        container.setCPUList(state.cpu64.indices.filter { state.cpu64[it] }.joinToString(","))
        container.setCPUListWoW64(state.cpu32.indices.filter { state.cpu32[it] }.joinToString(","))
        container.setSyncCpuTopology(state.syncCpu)
        container.putExtra("forceSsbs", if (state.forceSsbs) "1" else "0")
        container.putExtra("mangohudPreload", if (state.mangoPreload) "1" else "0")
        container.setGraphicsDriver(state.graphicsDriver)
        container.setGraphicsDriverConfig(state.graphicsConfig)
        container.setRendererNative(state.renderer == "EGL")
        container.setRendererPresentMode(state.rendererPresentMode)
        container.setRendererDriverId(state.rendererDriver)
        container.putExtra("rendererDriverFollowsVulkan", if (state.rendererDriverFollowsVulkan) "1" else "0")
        container.setRendererFilterMode(state.filterMode)
        state.rootSchedulerExtras.forEach { (key, value) -> container.putExtra(key, value) }
        container.putExtra("fsr4NpuPower", state.upscalerPower)
        container.putExtra("fsr4NpuSync", state.upscalerNpuSync)
        container.putExtra("fsr4NpuMode", state.upscalerMode)
        container.putExtra("fsr4NpuEngine", state.upscalerBackend)
        container.putExtra("fsr4Sharpness", state.upscalerSharpness.toString())
        container.setUseDisplayX(state.useDisplayX)
        container.setSurfaceFormat(state.surfaceFormat)
        container.setTrueDisplayX(state.trueDisplayX)
        container.setDisplayXPerformanceMode(state.displayXPerformanceMode)
        container.setDisplayXPresentAtRefreshRate(state.displayXPresentAtRefreshRate)
        container.setDXWrapper(state.wrapper)
        container.setDXWrapperConfig(state.wrapperConfig)
        container.setAudioDriver(state.audio)
        container.putExtra("oboeProfile", state.oboeProfile)
        container.putExtra("displayBackend", state.displayBackend)
        container.putExtra("shaderProfile", state.shaderProfile)
        container.putExtra("preload", state.preload)
        container.putExtra("oboeApi", state.oboeApi)
        container.putExtra("oboeAdaptive", if (state.oboeAdaptive) "1" else "0")
        container.putExtra("oboeExclusive", if (state.oboeExclusive) "1" else "0")
        val translator = arm64TranslatorChoiceId(state.emulator, state.runtime)
        container.setEmulator(if (arm64 && translator != "WOWBox64") translator else "Box64")
        container.setWinComponents(serializeContainerComponentsV2(state.components))
        container.setShowFPS(state.hudMode != 0)
        container.setFullscreenStretched(state.fullscreen)
        container.setExclusiveXInput(state.exclusive)
        var inputType = 0
        if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        container.setInputType(inputType)
        container.putExtra("controlsProfile", state.controlsProfile)
        container.putExtra(com.winlator.cmod.session.GamepadApi.KEY, state.padApi.ifEmpty { null })
        if (state.pcSpeed != com.winlator.cmod.inputcontrols.PcInput.DEFAULT_SPEED || container.getExtra(com.winlator.cmod.inputcontrols.PcInput.SPEED_KEY, "").isNotEmpty())
            container.putExtra(com.winlator.cmod.inputcontrols.PcInput.SPEED_KEY, String.format(java.util.Locale.ROOT, "%.1f", state.pcSpeed))
        container.setStartupSelection(state.startup.toByte())
        com.winlator.cmod.session.AdminRun.setContainer(container, state.runAsAdmin)
        container.setBox64Version(state.boxVersion)
        container.setBox64Preset(state.boxPreset)
        container.setFEXCoreVersion(state.fexVersion)
        container.setFEXCorePreset(state.fexPreset)
        container.cross86Preset = state.crossPreset
        container.putExtra(AvxMode.FEX, state.fexAvx)
        container.putExtra(AvxMode.CROSS, state.crossAvx)
        container.setDesktopTheme(containerDesktopThemeValueV2(state.desktopTheme, state.desktopBackground, state.wallpaperStamp))
        container.setMidiSoundFont(state.soundFont)
        container.setLC_ALL(state.locale)
        container.putExtra("hudMode", state.hudMode.toString())
        container.putExtra("hud_show_fps", state.showFps.toString())
        container.putExtra("hud_show_cpu", state.showCpu.toString())
        container.putExtra("hud_show_gpu", state.showGpu.toString())
        container.putExtra("hud_show_batt", state.showBatt.toString())
        container.putExtra("hud_show_ram", state.showRam.toString())
        container.putExtra("hud_show_renderer", state.showRenderer.toString())
        container.putExtra("hud_show_gpu_name", state.showGpuName.toString())
        container.putExtra("hud_show_cpu_temp", state.showCpuTemp.toString())
        container.putExtra("hud_show_battery_temp", state.showBatteryTemp.toString())
        container.putExtra("hud_show_charge_state", state.showChargeState.toString())
        container.putExtra("hud_show_cpu_clock", state.showCpuClock.toString())
        container.putExtra("hud_show_gpu_temp", state.showGpuTemp.toString())
        container.putExtra("hud_show_gpu_clock", state.showGpuClock.toString())
        container.putExtra("hud_show_lows", state.showLows.toString())
        container.putExtra("mouseWarpOverride", state.mouseWarp)
        container.putExtra(MediaDecoder.KEY_BACKEND, state.decoder)
        container.putExtra(MediaDecoder.KEY_SOFTWARE_DECODING, if (state.softwareDecoding) "1" else "0")
        container.putExtra("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
        container.putExtra("autoMesaGlVersionOverride", if (state.autoMesaGlVersionOverride) "1" else "0")
        container.saveData()
        applyMouseWarp(container)
    }

    val fingerprint = state.fingerprint()
    LaunchedEffect(editing?.id, fingerprint, arm64) {
        if (editing != null) runCatching { saveExisting(editing) }
    }

    fun editorSettings(): JSONObject = JSONObject().apply {
        put("name", state.name.trim().ifBlank { "Container-${manager.nextContainerId}" })
        put("screenSize", normalizeResolution(state.screen))
        put("envVars", state.envVars)
        put("cpuList", state.cpu64.indices.filter { state.cpu64[it] }.joinToString(","))
        put("cpuListWoW64", state.cpu32.indices.filter { state.cpu32[it] }.joinToString(","))
        put("syncCpuTopology", state.syncCpu)
        put("graphicsDriver", state.graphicsDriver)
        put("graphicsDriverConfig", state.graphicsConfig)
        put("rendererNative", state.renderer == "EGL")
        put("rendererPresentMode", state.rendererPresentMode)
        if (state.rendererDriver.isNotBlank()) put("rendererDriverId", state.rendererDriver)
        put("rendererFilterMode", state.filterMode)
        put("dxwrapper", state.wrapper)
        put("dxwrapperConfig", state.wrapperConfig)
        put("audioDriver", state.audio)
        put("emulator", state.emulator)
        put("wincomponents", serializeContainerComponentsV2(state.components))
        put("drives", state.drives)
        put("showFPS", state.hudMode != 0)
        put("fullscreenStretched", state.fullscreen)
        put("exclusiveXInput", state.exclusive)
        var inputType = 0
        if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        put("inputType", inputType)
        put("startupSelection", state.startup)
        put("box64Version", state.boxVersion)
        put("box64Preset", state.boxPreset)
        put("fexcoreVersion", state.fexVersion)
        put("fexcorePreset", state.fexPreset)
        put("cross86Preset", state.crossPreset)
        put("desktopTheme", containerDesktopThemeValueV2(state.desktopTheme, state.desktopBackground, state.wallpaperStamp))
        put("wineVersion", state.runtime)
        put("midiSoundFont", state.soundFont)
        put("lc_all", state.locale)
        put("extraData", JSONObject()
            .put(AvxMode.FEX, state.fexAvx)
            .put(AvxMode.CROSS, state.crossAvx)
            .put("rendererDriverFollowsVulkan", if (state.rendererDriverFollowsVulkan) "1" else "0")
            .put("hudMode", state.hudMode.toString())
            .put("hud_show_fps", state.showFps.toString())
            .put("hud_show_cpu", state.showCpu.toString())
            .put("hud_show_gpu", state.showGpu.toString())
            .put("hud_show_batt", state.showBatt.toString())
            .put("hud_show_ram", state.showRam.toString())
            .put("hud_show_renderer", state.showRenderer.toString())
            .put("hud_show_gpu_name", state.showGpuName.toString())
            .put("hud_show_cpu_temp", state.showCpuTemp.toString())
            .put("hud_show_battery_temp", state.showBatteryTemp.toString())
            .put("hud_show_charge_state", state.showChargeState.toString())
            .put("hud_show_cpu_clock", state.showCpuClock.toString())
            .put("hud_show_gpu_temp", state.showGpuTemp.toString())
            .put("hud_show_gpu_clock", state.showGpuClock.toString())
            .put("hud_show_lows", state.showLows.toString())
            .put("forceSsbs", if (state.forceSsbs) "1" else "0")
            .put("mangohudPreload", if (state.mangoPreload) "1" else "0")
            .put("fsr4NpuPower", state.upscalerPower)
            .put("fsr4NpuSync", state.upscalerNpuSync)
            .put("fsr4NpuMode", state.upscalerMode)
            .put("fsr4NpuEngine", state.upscalerBackend)
            .put("fsr4Sharpness", state.upscalerSharpness.toString())
            .put("mouseWarpOverride", state.mouseWarp)
            .put(MediaDecoder.KEY_BACKEND, state.decoder)
            .put(MediaDecoder.KEY_SOFTWARE_DECODING, if (state.softwareDecoding) "1" else "0")
            .put(com.winlator.cmod.inputcontrols.PcInput.SPEED_KEY, String.format(Locale.ROOT, "%.1f", state.pcSpeed))
            .put("useDisplayX", if (state.useDisplayX) "1" else "0")
            .put("surfaceFormat", state.surfaceFormat)
            .put("trueDisplayX", if (state.trueDisplayX) "1" else "0")
            .put("displayXPerformanceMode", if (state.displayXPerformanceMode) "1" else "0")
            .put("displayXPresentAtRefreshRate", if (state.displayXPresentAtRefreshRate) "1" else "0")
            .put("oboeProfile", state.oboeProfile)
            .put("displayBackend", state.displayBackend)
            .put("shaderProfile", state.shaderProfile)
            .put("preload", state.preload)
            .put("oboeApi", state.oboeApi)
            .put("oboeAdaptive", if (state.oboeAdaptive) "1" else "0")
            .put("oboeExclusive", if (state.oboeExclusive) "1" else "0")
            .put(com.winlator.cmod.session.GamepadApi.KEY, state.padApi)
            .put("controlsProfile", state.controlsProfile)
            .put(com.winlator.cmod.session.AdminRun.KEY, if (state.runAsAdmin) "1" else "0")
            .put("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
            .put("autoMesaGlVersionOverride", if (state.autoMesaGlVersionOverride) "1" else "0")
            .apply { state.rootSchedulerExtras.forEach { (key, value) -> put(key, value) } })
    }

    fun goBack() {
        if (copySource != null) onCopyEditBack(state.name, editorSettings().toString())
        else onBack()
    }

    BackHandler(enabled = copySource != null, onBack = ::goBack)

    fun createContainer() {
        if (creating || state.runtime.isBlank()) return
        if (editing == null && manager.isContainerNameTaken(requestedContainerName)) {
            nameConflict = true
            nameValidationRevision++
            return
        }
        nameConflict = false
        val wineInfo = WineInfo.fromIdentifier(context, contents, state.runtime)
        if (wineInfo.path.isNullOrBlank()) {
            Toast.makeText(context, uiStr(R.string.l_ed_selected_wine_proton_is_not_installed), Toast.LENGTH_LONG).show()
            return
        }
        try {
            val data = editorSettings()
            if (copySource != null) {
                onCopyCreate(requestedContainerName, data.toString())
                return
            }
            creating = true
            manager.createContainerFromEditorAsync(data, contents) { result ->
                creating = false
                when (result.status) {
                    ContainerManager.ContainerCreationStatus.CREATED -> {
                        applyMouseWarp(result.container)
                        onCreated()
                    }
                    ContainerManager.ContainerCreationStatus.NAME_TAKEN -> {
                        nameConflict = true
                        nameValidationRevision++
                    }
                    else -> Toast.makeText(context, uiStr(R.string.l_ed_unable_to_create_container), Toast.LENGTH_LONG).show()
                }
            }
        } catch (_: Exception) {
            creating = false
            Toast.makeText(context, uiStr(R.string.l_ed_unable_to_create_container), Toast.LENGTH_LONG).show()
        }
    }

    // YurNLator: an existing container can switch Wine / Proton too (asks first).
    val runtimeChoices = runtimeOptions
    var pendingRuntime by remember { mutableStateOf<String?>(null) }
    var switchingRuntime by remember { mutableStateOf(false) }
    LaunchedEffect(state.runtime, editing?.id) {
        val current = editing?.wineVersion
        if (editing != null && !switchingRuntime && state.runtime.isNotBlank() && current != null && state.runtime != current) {
            pendingRuntime = state.runtime
        }
    }
    pendingRuntime?.let { target ->
        val from = editing?.wineVersion.orEmpty()
        val labelOf = { id: String -> runtimeOptions.firstOrNull { it.id == id }?.label ?: id }
        val familyChange = runCatching {
            WineInfo.fromIdentifier(context, contents, from).isArm64EC != WineInfo.fromIdentifier(context, contents, target).isArm64EC
        }.getOrDefault(false)
        AppearanceAlertDialog(
            onDismissRequest = { },
            title = { Text(uiStr(R.string.l_ed_switch_to_1_s, labelOf(target))) },
            text = {
                Text(
                    uiStr(R.string.l_ed_games_saves_settings_and_the_registry, labelOf(target)) + if (familyChange) uiStr(R.string.l_ed_switch_family_change) else ""
                )
            },
            confirmButton = {
                TextButton(enabled = !switchingRuntime, onClick = {
                    val container = editing ?: return@TextButton
                    switchingRuntime = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { manager.switchWineVersion(container, target, contents) }
                        if (ok) {
                            if (familyChange) {
                                val toArm = runCatching { WineInfo.fromIdentifier(context, contents, target).isArm64EC }.getOrDefault(false)
                                state.emulator = if (toArm) "FEXCore" else "Box64"
                                state.boxVersion = if (toArm) DefaultVersion.WOWBOX64 else DefaultVersion.BOX64
                            }
                            Toast.makeText(context, uiStr(R.string.l_ed_now_using_1_s, labelOf(target)), Toast.LENGTH_SHORT).show()
                        } else {
                            state.runtime = from
                            Toast.makeText(context, uiStr(R.string.l_ed_couldn_t_switch_1_s_isn, labelOf(target)), Toast.LENGTH_LONG).show()
                        }
                        switchingRuntime = false
                        pendingRuntime = null
                    }
                }) { Text(if (switchingRuntime) uiStr(R.string.l_ed_switching) else uiStr(R.string.l_ed_switch)) }
            },
            dismissButton = {
                TextButton(enabled = !switchingRuntime, onClick = { state.runtime = from; pendingRuntime = null }) { Text(uiStr(R.string.l_qm_cancel)) }
            }
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text(if (editing == null) uiStr(R.string.l_ed_new_container) else state.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = ::goBack) { Icon(Icons.Outlined.ArrowBack, null) } },
                actions = {
                    CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                        GlossaryButton()
                    }
                }
            )
        },
        bottomBar = {
            if (editing == null) {
                Surface(color = Color.Transparent) {
                    Button(
                        onClick = ::createContainer,
                        enabled = state.runtime.isNotBlank() && !creating && taken != null && !containerNameTaken,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).height(50.dp),
                        shape = defaultActionShape
                    ) {
                        Text(if (creating) uiStr(R.string.l_ed_creating) else uiStr(R.string.l_ed_create_container), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) { padding ->
        if (landscape) {
            Row(
                Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    Modifier.width(220.dp).fillMaxHeight().padding(vertical = 10.dp),
                    color = Color.Transparent
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        item {
                            Text(
                                uiStr(R.string.l_ed_container_settings),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                        items(categories) { item -> EditorCategoryTile(item, category == item) { category = item } }
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight()
                        .onGloballyPositioned { settingsPaneBounds = it.boundsInWindow() },
                    contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (editing == null && copySource == null && category == "General") item("template") {
                        ContainerTemplateCard(template, onNormal = { template = "normal" }, onSetup = ::applySetupTemplate)
                    }
                    item(category) {
                        CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                            ContainerCategoryV2(
                                category, state, runtimeChoices, arm64, graphicsEntries,
                                wrapperEntries, audioEntries, localeEntries, soundFonts, fexPresets,
                                boxPresets, catalog, installing, containerNameTaken, ::changeContainerName,
                                ::installWine, ::installDriver, ::installRuntime
                            )
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(categories) { item -> EditorCategoryTile(item, category == item) { category = item } }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (editing == null && copySource == null && category == "General") item("template") {
                        ContainerTemplateCard(template, onNormal = { template = "normal" }, onSetup = ::applySetupTemplate)
                    }
                    item(category) {
                        ContainerCategoryV2(
                            category, state, runtimeChoices, arm64, graphicsEntries,
                            wrapperEntries, audioEntries, localeEntries, soundFonts, fexPresets,
                            boxPresets, catalog, installing, containerNameTaken, ::changeContainerName,
                            ::installWine, ::installDriver, ::installRuntime
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ContainerCategoryV2(
    category: String,
    s: ContainerEditorStateV2,
    runtimes: List<WineRuntimeOption>,
    arm64: Boolean,
    graphicsEntries: List<String>,
    wrapperEntries: List<String>,
    audioEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    fexPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    nameTaken: Boolean,
    onNameChanged: (String) -> Unit,
    installWine: (WineRuntimeOption) -> Unit,
    installDriver: (DriverOption) -> Unit,
    installRuntime: (String, String, (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val bitmap = ImageUtils.getBitmapFromUri(context, uri, 1280) ?: error("Unable to decode image")
                val target = WineThemeManager.getUserWallpaperFile(context)
                target.parentFile?.mkdirs()
                if (!ImageUtils.save(bitmap, target, Bitmap.CompressFormat.PNG, 100)) error("Unable to save image")
                val stamp = target.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                s.desktopBackground = "Image"
                s.wallpaperStamp = stamp
            }.onFailure {
                Toast.makeText(context, uiStr(R.string.l_ed_unable_to_set_wallpaper_image), Toast.LENGTH_SHORT).show()
            }
        }
    }

    when (category) {
        "General" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                SettingText("Name", s.name, onChanged = onNameChanged)
                if (nameTaken) {
                    Text(
                        uiStr(R.string.l_ed_container_name_taken),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                    )
                }
                SettingsDivider()
                SettingWineRuntimeChoice("Wine / Proton", s.runtime, runtimes, installing, installWine) { s.runtime = it }
            }
            SettingsCard {
                // 0 off, 2 YurNLator HUD, 3 MangoHud, 4 Bannerlator styles (the classic HUD, 1, opens the YurNLator one).
                val hudOff = uiStr(R.string.l_hud_mode_off)
                val hudYurNLator = uiStr(R.string.l_hud_mode_yurnlator)
                val hudBannerlator = uiStr(R.string.l_hud_mode_bannerlator)
                val hudMangoHud = uiStr(R.string.l_hud_mode_mangohud)
                val hudEntries = listOf(hudOff, hudYurNLator, hudBannerlator, hudMangoHud)
                val hudLabel = when (s.hudMode) { 0 -> hudOff; 3 -> hudMangoHud; 4 -> hudBannerlator; else -> hudYurNLator }
                SettingChoice("Performance HUD", hudLabel, hudEntries) {
                    s.hudMode = when (it) { hudMangoHud -> 3; hudBannerlator -> 4; hudYurNLator -> 2; else -> 0 }
                }
                ExpandSettings(s.hudMode in 1..2) {
                    SettingsDivider()
                    CollapsibleHudMetricTiles(
                        isOn = { index -> when (index) {
                            0 -> s.showFps
                            13 -> s.showLows
                            6 -> s.showRenderer
                            2 -> s.showGpu
                            8 -> s.showGpuClock
                            9 -> s.showGpuTemp
                            3 -> s.showCpu
                            10 -> s.showCpuClock
                            11 -> s.showCpuTemp
                            7 -> s.showRam
                            4 -> s.showBatt || s.showChargeState
                            12 -> s.showBatteryTemp
                            14 -> s.showGpuName
                            else -> false
                        } },
                        onToggle = { index, enabled -> when (index) {
                            0 -> s.showFps = enabled
                            13 -> s.showLows = enabled
                            6 -> s.showRenderer = enabled
                            2 -> s.showGpu = enabled
                            8 -> s.showGpuClock = enabled
                            9 -> s.showGpuTemp = enabled
                            3 -> s.showCpu = enabled
                            10 -> s.showCpuClock = enabled
                            11 -> s.showCpuTemp = enabled
                            7 -> s.showRam = enabled
                            4 -> { s.showBatt = enabled; s.showChargeState = enabled }
                            12 -> s.showBatteryTemp = enabled
                            14 -> s.showGpuName = enabled
                        } }
                    )
                }
                SettingsDivider()
                // Loaded hidden with the games, so the quick menu can switch MangoHud on any time (a small cost).
                SettingToggle("Keep MangoHud ready", s.mangoPreload) { s.mangoPreload = it }
            }
            SettingsCard {
                SettingChoice("Locale (LC_ALL)", localeDisplayValue(s.locale), localeEntries) {
                    s.locale = normalizeLocaleValue(it)
                }
                SettingsDivider()
                SettingChoice(
                    "Audio Driver",
                    audioEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.audio, true) } ?: s.audio,
                    audioEntries
                ) { s.audio = StringUtils.parseIdentifier(it) }
                if (s.audio == "oboe") {
                    SettingsDivider()
                    val latencyLabel = when (s.oboeProfile) {
                        "ultra" -> "Low Latency"
                        "stable" -> "Stable"
                        else -> "Automatic"
                    }
                    SettingChoice("Oboe latency", latencyLabel, listOf("Automatic", "Low Latency", "Stable")) {
                        s.oboeProfile = when (it) {
                            "Low Latency" -> "ultra"
                            "Stable" -> "stable"
                            else -> "low"
                        }
                    }
                    SettingsDivider()
                    val apiLabel = when (s.oboeApi) {
                        "aaudio" -> "AAudio"
                        "opensles" -> "OpenSL ES"
                        else -> "Automatic"
                    }
                    SettingChoice("Oboe backend", apiLabel, listOf("Automatic", "AAudio", "OpenSL ES")) {
                        s.oboeApi = when (it) {
                            "AAudio" -> "aaudio"
                            "OpenSL ES" -> "opensles"
                            else -> "auto"
                        }
                    }
                }
                SettingsDivider()
                SettingChoice("MIDI SoundFont", s.soundFont.ifBlank { "Disabled" }, soundFonts) {
                    s.soundFont = if (it == "Disabled") "" else it
                }
                SettingsDivider()
            }
            SettingsCard {
                SettingChoice("Desktop Background", s.desktopBackground, listOf("Image", "Solid Color")) { s.desktopBackground = it }
                if (s.desktopBackground == "Image") {
                    SettingsDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                uiStr(R.string.l_ed_wallpaper_image),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                if (s.wallpaperStamp > 0L) uiStr(R.string.l_ed_custom_image) else uiStr(R.string.l_ed_default_wallpaper),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        TextButton(onClick = { wallpaperPicker.launch("image/*") }) {
                            Text(if (s.wallpaperStamp > 0L) uiStr(R.string.l_qm_change) else uiStr(R.string.l_ed_choose))
                        }
                    }
                }
                SettingsDivider()
                SettingChoice("Desktop Theme", s.desktopTheme, listOf("Dark", "Light")) { s.desktopTheme = it }
                SettingsDivider()
                SettingToggle("Fullscreen Stretched", s.fullscreen) { s.fullscreen = it }
                SettingsDivider()
                SettingChoice("Mouse Warp Override", s.mouseWarp, listOf("disable", "enable", "force")) { s.mouseWarp = it }
            }
            // Drive letters (D:–Z: → phone folders); for a new container they can be set once it exists.
            s.editing?.let { ShortcutDriveLettersEditorV2(it) }
        }

        "Video" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                ResolutionSetting(s.screen) { s.screen = it }
                SettingsDivider()
                com.winlator.cmod.ui.settings.ShaderSettings(s.shaderProfile, false) { s.shaderProfile = it }
                SettingsDivider()
                com.winlator.cmod.ui.settings.PreloadSetting(s.preload, false) {
                    s.preload = it
                }
                SettingsDivider()
                SettingMappedChoice("Display backend", s.displayBackend,
                    linkedMapOf("x11" to "X11", "xplus" to "X++", "wayland" to "Wayland (experimental)"), inline = true) { s.displayBackend = it }
                if (s.displayBackend == "wayland") Text(
                    uiStr(R.string.l_ed_needs_a_bannerlator_proton_layer_with),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                SettingsDivider()
                SettingChoice("Renderer", s.renderer, listOf("Vulkan", "EGL"), inline = true) {
                    s.renderer = it
                    if (it == "EGL" && s.filterMode > 1) s.filterMode = 0
                }
                SettingsDivider()
                GpuNameSetting(s.gpuName) { s.gpuName = it; s.graphics("gpuName", it) }
                SettingsDivider()
                VideoMemoryLimitSetting(s.maxMemory) {
                    s.maxMemory = it; s.graphics("maxDeviceMemory", it)
                }
                BcnConfigurationSetting(context, s.graphicsConfig) { s.graphicsConfig = it }
            }
            AdrenoUpscalerSetting(
                context,
                AdrenoUpscalerConfig(s.upscalerMode, s.upscalerBackend, s.upscalerPower, s.upscalerNpuSync, s.upscalerSharpness)
            ) {
                s.upscalerMode = it.mode
                s.upscalerBackend = it.backend
                s.upscalerPower = it.power
                s.upscalerNpuSync = it.npuSync
                s.upscalerSharpness = it.sharpness
            }
            EditorAdvancedCard {
                ColorOrderSetting(s.surfaceFormat) { s.surfaceFormat = it }
                if (s.renderer != "DisplayX") {
                    SettingsDivider()
                    val filters = if (s.renderer == "EGL") listOf("Bilinear", "Nearest neighbor")
                    else listOf(
                        "Bilinear",
                        "Nearest neighbor",
                        "Snapdragon Super Resolution",
                        "AMD FidelityFX Super Resolution",
                        "Lanczos 2 (16-tap)"
                    )
                    SettingChoice("Texture Filter", filters.getOrElse(s.filterMode) { filters.first() }, filters) {
                        s.filterMode = filters.indexOf(it).coerceAtLeast(0)
                    }
                }
                catalog?.let { c ->
                    SettingsDivider()
                    RendererDriverChoice(s.rendererDriver, c) {
                        s.rendererDriver = it
                        s.rendererDriverFollowsVulkan = it.equals(s.driverVersion, true)
                    }
                }
                when (s.renderer) {
                    "Vulkan" -> {
                        SettingsDivider()
                        SettingChoice("Vulkan Version", s.vulkanVersion, listOf("1.1", "1.2", "1.3"), inline = true) {
                            s.vulkanVersion = it; s.graphics("vulkanVersion", it)
                        }
                    }
                    "EGL" -> if (GPUInformation.isAdrenoGPU(context)) {
                        SettingsDivider()
                        SettingChoice(
                            "Graphics Driver",
                            graphicsEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.graphicsDriver, true) } ?: s.graphicsDriver,
                            graphicsEntries
                        ) { s.selectGraphicsDriver(StringUtils.parseIdentifier(it)) }
                    }
                }
                SettingsDivider()
                ContainerVulkanExtensionsV2(context, s.driverVersion, s.blacklistedExtensions) {
                    s.graphics("blacklistedExtensions", it)
                }
                VulkanExtensionsUsageHint()
                SettingsDivider()
                SettingChoice("Driver Present Mode", s.driverPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) {
                    s.driverPresentMode = it; s.graphics("presentMode", it)
                }
                SettingsDivider()
                SettingToggle("Sync Frame", s.syncFrame) { s.syncFrame = it; s.graphics("syncFrame", if (it) "1" else "0") }
                SettingsDivider()
                SettingToggle("Disable Present Wait", s.disablePresentWait) {
                    s.disablePresentWait = it; s.graphics("disablePresentWait", if (it) "1" else "0")
                }
                SettingsDivider()
                SettingChoice("Resource Type", s.resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) {
                    s.resourceType = it; s.graphics("resourceType", it)
                }
                if (s.renderer != "EGL") {
                    SettingsDivider()
                    SettingChoice("Present Mode", s.rendererPresentMode, listOf("fifo", "mailbox"), inline = true) {
                        s.rendererPresentMode = it
                    }
                }
                if (isTurnipDriver(s.driverVersion)) {
                    SettingsDivider()
                    SettingChoice("Rendering Mode", turnipRenderingMode(s.envVars), turnipRenderingModes) {
                        s.setEnvironment(withTurnipRenderingMode(s.envVars, it))
                    }
                }
                if (s.renderer == "DisplayX") {
                    SettingsDivider()
                    SettingToggle("Bypass X11", s.trueDisplayX) { s.trueDisplayX = it }
                    SettingsDivider()
                    SettingToggle("Performance mode", s.displayXPerformanceMode) { s.displayXPerformanceMode = it }
                    SettingsDivider()
                    SettingToggle("Present at refresh rate", s.displayXPresentAtRefreshRate) { s.displayXPresentAtRefreshRate = it }
                }
            }
        }

        "Compatibility" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DriverSection("Драйвер и обёртка Vulkan", "Vulkan driver and wrapper")
            SettingsCard {
                DriverAndWrapperSettings(
                    driver = s.driverVersion,
                    wrapper = readConfig(s.graphicsConfig, "wrapper", ';'),
                    bcnEmulation = readConfig(s.graphicsConfig, "bcnEmulation", ';'),
                    catalog = catalog,
                    installing = installing,
                    onInstallDriver = installDriver,
                    onDriverSelected = { s.selectVulkanDriver(it, catalog?.rendererDrivers?.keys.orEmpty()) },
                    onWrapperSelected = { s.graphics("wrapper", it) },
                    onPairSelected = { s.selectVulkanDriver(it.driver, catalog?.rendererDrivers?.keys.orEmpty(), it.wrapper) },
                )
            }
            DriverSection("DirectX и DirectDraw", "DirectX and DirectDraw")
            SettingsCard {
                val shownWrapper = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.wrapper, true) } ?: s.wrapper
                SettingChoice("DX Wrapper", shownWrapper, wrapperEntries) { s.wrapper = StringUtils.parseIdentifier(it) }
                if (s.wrapper.contains("dxvk", true)) {
                    SettingsDivider()
                    DxvkConfigurationSetting(
                        s.wrapperConfig, s.dxvkVersion, s.vkd3dVersion, catalog, installing, installRuntime,
                        onApply = { s.wrapperConfig = it }
                    )
                    SettingsDivider()
                    SettingChoice("DDraw Wrapper", s.ddrawWrapper, listOf("none", "wined3d", "cnc-ddraw", "dd7to9", "d7vk")) {
                        s.ddrawWrapper = it; s.wrapperValue("ddrawrapper", it)
                    }
                } else {
                    WineD3dAdvancedSettings(s.wrapperConfig, s::wrapperValue)
                }
            }
            DriverSection("Эмулятор и профиль процессора", "CPU emulator and preset")
            SettingsCard {
                val translator = arm64TranslatorChoiceId(s.emulator, s.runtime)
                if (arm64) {
                    SettingArm64Translator(s.runtime, translator) { s.emulator = it }
                }
                if (arm64 && Cross86Runtime.selected(translator)) {
                    SettingsDivider()
                    SettingPresetChoice(uiStr(R.string.l_cross86_preset), PresetKind.CROSS86, s.crossPreset,
                        s.crossScope, crossRevision = Cross86Runtime.revision(translator)) { s.crossPreset = it }
                } else if (arm64) {
                    catalog?.let { c ->
                        SettingsDivider()
                        SettingInstallChoice("FEXCore Version", s.fexVersion, c.fex, installing, "FEXCore", { v ->
                            installRuntime("FEXCore", v) { installed -> s.fexVersion = installed }
                        }) { s.fexVersion = it }
                    }
                    SettingsDivider()
                    SettingPresetChoice("FEXCore Preset", PresetKind.FEXCORE, s.fexPreset, "container-${s.editing?.id ?: "new"}") { s.fexPreset = it }
                }
                if (arm64) {
                    if (Cross86Runtime.selected(translator)) AvxSetting(true, s.crossAvx) { s.crossAvx = it }
                    else AvxSetting(false, s.fexAvx) { s.fexAvx = it }
                }
                if (!arm64 || translator == "WOWBox64") {
                    catalog?.let { c ->
                        val type = if (arm64) "WOWBox64" else "Box64"
                        val versions = if (arm64) c.wow else c.box
                        if (arm64) SettingsDivider()
                        SettingInstallChoice("$type Version", s.boxVersion, versions, installing, type, { v ->
                            installRuntime(type, v) { installed -> s.boxVersion = installed }
                        }) { s.boxVersion = it }
                    }
                    SettingsDivider()
                    SettingPresetChoice(if (arm64) "WOWBox64 Preset" else "Box64 Preset", PresetKind.BOX64, s.boxPreset, "container-${s.editing?.id ?: "new"}") { s.boxPreset = it }
                }
            }
            RootSchedulerSetting(context, s.rootScheduler) { s.rootScheduler = it }
            SettingsCard {
                SettingToggle("Sync CPU Topology", s.syncCpu) { s.syncCpu = it }
                if (GPUInformation.isAdrenoGPU(context)) {
                    SettingsDivider()
                    SettingToggle("Force SSBS (CPU speed fix, arm64ec)", s.forceSsbs) { s.forceSsbs = it }
                }
                SettingsDivider()
                CpuAffinitySelectors(
                    s.cpu64, s.cpu32,
                    on64Change = { values -> values.forEachIndexed { index, checked -> s.cpu64[index] = checked } },
                    on32Change = { values -> values.forEachIndexed { index, checked -> s.cpu32[index] = checked } }
                )
            }
            GameFolderDllPreference(s.envVars, onChanged = s::setEnvironment)
        }

        "Input" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                com.winlator.cmod.ui.settings.ControlsLayoutSetting(s.layoutEditor, s.controlsProfile) { s.controlsProfile = it }
                SettingsDivider()
                SettingMappedChoice("Gamepad API", s.padApi, linkedMapOf("" to "Auto", "xinput" to "XInput", "both" to "XInput + DirectInput", "pc" to "PC (keyboard + mouse)")) { s.choosePadApi(it) }
                if (s.padApi == com.winlator.cmod.session.GamepadApi.PC)
                    com.winlator.cmod.ui.settings.PcStickSpeedSetting(s.pcSpeed) { s.pcSpeed = it }
            }
        }

        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                val startupEntries = listOf(
                    "Normal (Load all services)",
                    "Essential (Load only essential services)",
                    "Aggressive (Stop services on startup)"
                )
                SettingChoice("Startup Selection", startupEntries[s.startup.coerceIn(0, 2)], startupEntries) {
                    s.startup = startupEntries.indexOf(it).coerceAtLeast(0)
                }
                SettingsDivider()
                SettingToggle("Run programs as administrator", s.runAsAdmin) { s.runAsAdmin = it }
                SettingsDivider()
                SettingSyncChoice(s.envVars) { s.setEnvironment(it) }
            }
            EnvironmentVariablesEditor(
                s.envVars,
                onChanged = s::setEnvironment,
                fexDiskCacheDefault = fexDiskCacheDefault(context, s.fexVersion.takeIf { arm64 }, s.fexPreset)
            )
            SettingsCard {
                containerComponentRowsV2.forEachIndexed { index, (key, label) ->
                    val entries = listOf("Builtin (Wine)", "Native (Windows)")
                    val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                    SettingChoice(label, selected, entries) { s.components[key] = entries.indexOf(it).coerceAtLeast(0) }
                    if (index != containerComponentRowsV2.lastIndex) SettingsDivider()
                }
            }
            CodecsCard(s.decoder, s.softwareDecoding, { s.decoder = it }, { s.softwareDecoding = it })
            s.editing?.let { editing ->
                val paneBounds = LocalSettingsPaneBounds.current
                SettingsCard {
                    androidx.compose.material3.TextButton(
                        onClick = { com.winlator.cmod.ui.components.WindowsComponentsDialog.show(context, editing, paneBounds) },
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) { Text(uiStr(R.string.l_ed_download_windows_components_visual_c_net)) }
                }
            }
        }
    }
}

@Composable
private fun ContainerVulkanExtensionsV2(
    context: Context,
    driver: String,
    blacklisted: String,
    onChanged: (String) -> Unit
) {
    val extensions = remember(driver) {
        runCatching { GPUInformation.enumerateExtensions(driver, context).toList().sorted() }.getOrDefault(emptyList())
    }
    if (extensions.isEmpty()) {
        SettingText("Disabled Vulkan Extensions", blacklisted, 2) { onChanged(it.replace(" ", "")) }
        return
    }
    val disabled = blacklisted.split(',').map(String::trim).filter(String::isNotBlank).toSet()
    val enabledCount = extensions.count { it !in disabled }
    var open by remember { mutableStateOf(false) }
    Surface(onClick = { open = true }, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(uiStr(R.string.l_ed_vulkan_extensions), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(uiStr(R.string.l_ed_1_d_of_2_d_enabled, enabledCount, extensions.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        }
    }
    if (open) {
        val selected = remember(blacklisted, open, extensions) {
            mutableStateListOf<String>().apply { addAll(extensions.filter { it !in disabled }) }
        }
        AppearanceAlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onChanged(extensions.filterNot { it in selected }.joinToString(",")); open = false
                }) { Text(uiStr(R.string.l_ed_done)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(uiStr(R.string.l_qm_cancel)) } },
            title = { Text(uiStr(R.string.l_ed_vulkan_extensions)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(extensions) { extension ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = extension in selected,
                                onCheckedChange = { checked ->
                                    if (checked) { if (extension !in selected) selected.add(extension) } else selected.remove(extension)
                                }
                            )
                            Text(extension, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                        }
                    }
                }
            }
        )
    }
}

private fun loadContainerSoundFontsV2(context: Context): List<String> {
    val result = linkedSetOf("Disabled", MidiManager.DEFAULT_SF2_FILE)
    MidiManager.getSoundFontDir(context).listFiles()?.filter(File::isFile)?.sortedBy { it.name.lowercase() }?.forEach { result.add(it.name) }
    return result.toList()
}

private fun parseContainerComponentsV2(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    containerComponentRowsV2.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}

private fun serializeContainerComponentsV2(values: Map<String, Int>): String = containerComponentRowsV2.joinToString(",") { (key, _) ->
    "$key=${values[key] ?: 0}"
}

private fun containerDesktopThemeValueV2(theme: String, background: String, wallpaperStamp: Long): String {
    val themeId = if (theme.equals("Light", true)) WineThemeManager.Theme.LIGHT else WineThemeManager.Theme.DARK
    val backgroundId = if (background.equals("Solid Color", true)) WineThemeManager.BackgroundType.COLOR else WineThemeManager.BackgroundType.IMAGE
    return if (backgroundId == WineThemeManager.BackgroundType.IMAGE)
        "$themeId,$backgroundId,#0277bd,$wallpaperStamp"
    else
        "$themeId,$backgroundId,#0277bd"
}

/** New container: a normal one, or one for installing games from setup files / repacks. */
@Composable
private fun ContainerTemplateCard(selected: String, onNormal: () -> Unit, onSetup: () -> Unit) {
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiStr(R.string.l_tpl_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionFilterChip(useAppearanceEffects = true, selected = selected == "normal", onClick = onNormal,
                    label = { Text(uiStr(R.string.l_tpl_normal)) })
                SelectionFilterChip(useAppearanceEffects = true, selected = selected == "setup", onClick = onSetup,
                    label = { Text(uiStr(R.string.l_tpl_setup)) })
            }
            if (selected == "setup") {
                Text(uiStr(R.string.l_tpl_setup_summary), style = MaterialTheme.typography.bodySmall)
                Text(uiStr(R.string.l_tpl_setup_warning), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
