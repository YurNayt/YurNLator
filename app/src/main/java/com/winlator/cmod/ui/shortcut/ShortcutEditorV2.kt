@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlator.cmod.ui.shortcut

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import com.winlator.cmod.ui.theme.ThemedTextButton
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
import com.winlator.cmod.ui.settings.SessionLogSettings
import com.winlator.cmod.session.SessionLogs
import androidx.preference.PreferenceManager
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
import com.winlator.cmod.ui.settings.CodecsRows
import com.winlator.cmod.ui.settings.AdrenoUpscalerConfig
import com.winlator.cmod.ui.settings.AdrenoUpscalerSetting
import com.winlator.cmod.ui.settings.RootSchedulerConfig
import com.winlator.cmod.ui.settings.RootSchedulerSetting
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.RootThermalManager
import com.winlator.cmod.core.Fsr4NpuManager
import com.winlator.cmod.ui.settings.PresetKind
import com.winlator.cmod.ui.settings.SettingSyncChoice
import com.winlator.cmod.ui.settings.SettingPresetChoice
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.contents.ContentFileImport
import com.winlator.cmod.core.GpuProfileManager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.PlayArrow
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.winlator.cmod.R
import com.winlator.cmod.ShortcutsFragment
import com.winlator.cmod.XrActivity
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.container.ShortcutRenamer
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.OpenGLDriverDefaults
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.store.GameMetadata
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.midi.MidiManager
import com.winlator.cmod.ui.settings.ContainersSettingsActivity
import com.winlator.cmod.session.LaunchConfig
import com.winlator.cmod.ui.settings.CpuAffinitySelectors
import com.winlator.cmod.ui.settings.DriverOption
import com.winlator.cmod.ui.settings.DxvkConfigurationSetting
import com.winlator.cmod.ui.settings.EnvironmentVariablesEditor
import com.winlator.cmod.ui.settings.GameFolderDllPreference
import com.winlator.cmod.ui.settings.GpuNameSetting
import com.winlator.cmod.ui.settings.SettingChoice
import com.winlator.cmod.ui.settings.VideoMemoryLimitSetting
import com.winlator.cmod.ui.settings.SettingWineRuntimeChoice
import com.winlator.cmod.ui.settings.DriverSection
import com.winlator.cmod.ui.settings.DriverAndWrapperSettings
import com.winlator.cmod.ui.settings.fristOneRrGraphicsConfig
import com.winlator.cmod.ui.settings.SettingInstallChoice
import com.winlator.cmod.ui.settings.RendererDriverChoice
import com.winlator.cmod.ui.settings.SettingMappedChoice
import com.winlator.cmod.ui.settings.SettingText
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.settings.SettingsCatalog
import com.winlator.cmod.ui.settings.SettingsDivider
import com.winlator.cmod.ui.settings.WineRuntimeOption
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
import com.winlator.cmod.ui.container.ResolutionSetting
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.writeConfig
import com.winlator.cmod.winhandler.WinHandler
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

internal val shortcutComponentRowsV2 = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to "Visual C++ 2010"
)

private val execArgumentPresetsV2 = listOf(
    "-force-gfx-direct",
    "-force-d3d11-singlethreaded",
    "-force-dx9",
    "-force-d3d9",
    "-force-d3d11",
    "--force-gfx-direct",
    "--force-d3d11-singlethreaded",
    "--force-dx9",
    "--force-d3d9",
    "--force-d3d11",
    "/d3d9"
)


private class ShortcutEditorStateV2(
    shortcut: Shortcut,
    initialName: String,
    nameInput: MutableState<TextFieldValue>,
    runtimeArm64: Boolean
) {
    var shortcut by mutableStateOf(shortcut)
    val container: Container = shortcut.container
    var initialName by mutableStateOf(initialName)
    var wineVersion by mutableStateOf(shortcut.wineVersion)
    var arm64 by mutableStateOf(runtimeArm64)

    var nameInput by nameInput
    var screen by mutableStateOf(normalizeResolution(shortcut.getExtra("screenSize", container.getScreenSize())))
    private fun readRootScheduler() = RootSchedulerConfig.from(
        RootThermalManager.resolveConfig(container, this.shortcut),
        RootThermalManager.normalizeMode(this.shortcut.getExtra(RootThermalManager.EXTRA_MODE), true)
    )

    var rootScheduler by mutableStateOf(readRootScheduler())
        private set

    var renderer by mutableStateOf(if (shortcut.getUseDisplayX()) "DisplayX" else if (shortcut.getRendererNative()) "EGL" else "Vulkan")
    var presentMode by mutableStateOf(shortcut.getRendererPresentMode())
    /** "" = container default, "x11", "wayland". */
    var shaderProfile by mutableStateOf(shortcut.getExtra("shaderProfile", ""))
    var preload by mutableStateOf(shortcut.getExtra("preload", ""))
    var displayBackend by mutableStateOf(shortcut.getExtra("displayBackend", ""))
    var rendererDriver by mutableStateOf(shortcut.getRendererDriverId())
    var filterMode by mutableIntStateOf(shortcut.getRendererFilterMode())
    var upscalerPower by mutableStateOf(Fsr4NpuManager.resolvePower(container, shortcut))
    var upscalerNpuSync by mutableStateOf(Fsr4NpuManager.resolveNpuSync(container, shortcut))
    var upscalerMode by mutableStateOf(com.winlator.cmod.core.Fsr4NpuManager.resolveMode(container, shortcut))
    var upscalerBackend by mutableStateOf(com.winlator.cmod.core.Fsr4NpuManager.resolveEngine(container, shortcut))
    var upscalerSharpness by mutableIntStateOf(com.winlator.cmod.core.Fsr4NpuManager.resolveSharpnessPct(container, shortcut))
    var surfaceFormat by mutableStateOf(shortcut.getSurfaceFormat())
    var trueDisplayX by mutableStateOf(shortcut.getTrueDisplayX())
    var displayXPerformanceMode by mutableStateOf(shortcut.getDisplayXPerformanceMode())
    var displayXPresentAtRefreshRate by mutableStateOf(shortcut.getDisplayXPresentAtRefreshRate())

    var graphicsDriver by mutableStateOf(StringUtils.parseIdentifier(shortcut.getExtra("graphicsDriver", container.getGraphicsDriver())))
    private val defaultDriverVersion = runCatching {
        val context = container.manager.context
        GpuProfileManager.defaultGraphicsDriverVersion(context)
    }.getOrDefault(DefaultVersion.WRAPPER)
    var graphicsConfig by mutableStateOf(
        shortcut.getExtra("graphicsDriverConfig", container.getGraphicsDriverConfig()).let { raw ->
            if (readConfig(raw, "version", ';').isBlank()) writeConfig(raw, "version", defaultDriverVersion, ';') else raw
        }
    )
    var driverVersion by mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { defaultDriverVersion })
    var rendererDriverFollowsVulkan by mutableStateOf(
        shortcut.getExtra("rendererDriverFollowsVulkan", container.getExtra("rendererDriverFollowsVulkan", ""))
            .takeIf { it.isNotBlank() }?.let { it == "1" }
            ?: (rendererDriver == "system" || rendererDriver.equals(driverVersion, true))
    )
    var vulkanVersion by mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" })
    var maxMemory by mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" })
    var graphicsPresentMode by mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" })
    var syncFrame by mutableStateOf(readConfig(graphicsConfig, "syncFrame", ';') == "1")
    var disablePresentWait by mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1")
    var resourceType by mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" })
    var gpuName by mutableStateOf(readConfig(graphicsConfig, "gpuName", ';').ifBlank { "Device" })
    var blacklistedExtensions by mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';'))

    var audio by mutableStateOf(StringUtils.parseIdentifier(shortcut.getExtra("audioDriver", container.getAudioDriver())))
    var oboeProfile by mutableStateOf(shortcut.getExtra("oboeProfile", container.getExtra("oboeProfile", "low")))
    var oboeApi by mutableStateOf(shortcut.getExtra("oboeApi", container.getExtra("oboeApi", "auto")))
    var oboeAdaptive by mutableStateOf(shortcut.getExtra("oboeAdaptive", container.getExtra("oboeAdaptive", "1")) != "0")
    var oboeExclusive by mutableStateOf(shortcut.getExtra("oboeExclusive", container.getExtra("oboeExclusive", "0")) == "1")
    var wrapper by mutableStateOf(StringUtils.parseIdentifier(shortcut.getExtra("dxwrapper", container.getDXWrapper())))
    var wrapperConfig by mutableStateOf(shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig()))
    val dxvkVersion get() = readConfig(wrapperConfig, "version", ',').ifBlank { DefaultVersion.DXVK }
    val vkd3dVersion get() = readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D }
    var ddrawWrapper by mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "wined3d" })

    private val emulatorRaw = StringUtils.parseIdentifier(shortcut.getExtra("emulator", container.getEmulator()))
    var emulator by mutableStateOf(if (arm64) arm64TranslatorChoiceId(emulatorRaw, wineVersion) else "Box64")
    var fexVersion by mutableStateOf(shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion().orEmpty()))
    var boxVersion by mutableStateOf(shortcut.getExtra("box64Version", container.getBox64Version().orEmpty()))
    var fexAvx by mutableStateOf(shortcut.getExtra(AvxMode.FEX, AvxMode.INHERIT))
    var crossAvx by mutableStateOf(shortcut.getExtra(AvxMode.CROSS, AvxMode.INHERIT))
    var fexPreset by mutableStateOf(shortcut.getExtra("fexcorePreset", container.getFEXCorePreset()))
    var crossPreset by mutableStateOf(shortcut.getExtra("cross86Preset", container.cross86Preset))
    var boxPreset by mutableStateOf(shortcut.getExtra("box64Preset", container.getBox64Preset()))

    val layoutEditor = com.winlator.cmod.ui.settings.LayoutEditorState()
    var controlsProfile by mutableStateOf(shortcut.getExtra("controlsProfile", ""))
    var fullscreen by mutableStateOf(shortcut.getExtra("fullscreenStretched", "0") == "1")
    private var inputType by mutableIntStateOf(shortcut.getExtra("inputType", container.getInputType().toString()).toIntOrNull() ?: container.getInputType())
    var exclusive by mutableStateOf(shortcut.getExtra("exclusiveXInput").let { if (it.isBlank()) container.isExclusiveXInput() else it == "1" })
    var xinput by mutableStateOf((inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()) != 0)
    var dinput by mutableStateOf((inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()) != 0)
    var padApi by mutableStateOf(shortcut.getExtra(com.winlator.cmod.session.GamepadApi.KEY))
    fun choosePadApi(v: String) {
        padApi = v
        com.winlator.cmod.session.GamepadApi.save(container, shortcut, v)
    }
    var disableXInput by mutableStateOf(shortcut.getExtra("disableXinput", "0") == "1")
    var relativeMouse by mutableStateOf(shortcut.getExtra("enableRelativeMouse", "0") == "1")
    var disableMouse by mutableStateOf(shortcut.getExtra("disableMouse", "0") == "1")
    var simulatedTouch by mutableStateOf(shortcut.getExtra("simTouchScreen", "0") == "1")
    /** MangoHud loaded hidden with the game: the game's own value, else the container's. */
    var mangoPreload by mutableStateOf(shortcut.getExtra("mangohudPreload", container.getExtra("mangohudPreload", "0")) == "1")
    var syncCpu by mutableStateOf(shortcut.getExtra("syncCpuTopology", if (container.isSyncCpuTopology()) "1" else "0") == "1")
    /** Force SSBS: the game's own "1" / "0", else the container's (on by default). */
    var forceSsbs by mutableStateOf(shortcut.getExtra("forceSsbs", container.getExtra("forceSsbs", "1")) != "0")
    private val cpuLists = LaunchConfig.affinityLists(container, shortcut)
    val cpu64 = affinitySelection(cpuLists.first)
    val cpu32 = affinitySelection(cpuLists.second)

    private fun affinitySelection(raw: String) = mutableStateListOf<Boolean>().apply {
        val count = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val selected = raw.split(',').map(String::trim).toSet()
        addAll(List(count) { it.toString() in selected })
    }

    var startup by mutableIntStateOf(shortcut.getExtra("startupSelection", container.getStartupSelection().toString()).toIntOrNull()?.coerceIn(0, 2) ?: 0)
    var sharpnessEffect by mutableStateOf(shortcut.getExtra("sharpnessEffect", "None"))
    var sharpnessLevel by mutableStateOf(shortcut.getExtra("sharpnessLevel", "100"))
    var sharpnessDenoise by mutableStateOf(shortcut.getExtra("sharpnessDenoise", "100"))
    var lcAll by mutableStateOf(shortcut.getExtra("lc_all", container.getLC_ALL()))
    var gameLang by mutableStateOf(shortcut.getExtra(com.winlator.cmod.session.GameLanguage.KEY))
    var midiSoundFont by mutableStateOf(shortcut.getExtra("midiSoundFont", container.getMIDISoundFont()))
    var execArgs by mutableStateOf(shortcut.getExtra("execArgs"))
    var autoMesaGlVersionOverride by mutableStateOf(
        shortcut.getExtra(
            "autoMesaGlVersionOverride",
            container.getExtra("autoMesaGlVersionOverride", "0")
        ) == "1"
    )
    var envVars by mutableStateOf(shortcut.getExtra("envVars", container.getEnvVars()))
    var winlatorHudMode by mutableIntStateOf(
        shortcut.getExtra("hudMode", container.getExtra("hudMode", if (container.isShowFPS) "1" else "0")).toIntOrNull() ?: 0
    )
    var hudShowFps by mutableStateOf(shortcut.getExtra("hud_show_fps", container.getExtra("hud_show_fps", "true")) != "false")
    var hudShowCpu by mutableStateOf(shortcut.getExtra("hud_show_cpu", container.getExtra("hud_show_cpu", "true")) != "false")
    var hudShowGpu by mutableStateOf(shortcut.getExtra("hud_show_gpu", container.getExtra("hud_show_gpu", "true")) != "false")
    var hudShowBattery by mutableStateOf(shortcut.getExtra("hud_show_batt", container.getExtra("hud_show_batt", "true")) != "false")
    var hudShowRam by mutableStateOf(shortcut.getExtra("hud_show_ram", container.getExtra("hud_show_ram", "true")) != "false")
    var hudShowRenderer by mutableStateOf(shortcut.getExtra("hud_show_renderer", container.getExtra("hud_show_renderer", "true")) != "false")
    var hudShowGpuName by mutableStateOf(shortcut.getExtra("hud_show_gpu_name", container.getExtra("hud_show_gpu_name", "true")) != "false")
    var hudShowCpuTemp by mutableStateOf(shortcut.getExtra("hud_show_cpu_temp", container.getExtra("hud_show_cpu_temp", "true")) != "false")
    var hudShowBatteryTemp by mutableStateOf(shortcut.getExtra("hud_show_battery_temp", container.getExtra("hud_show_battery_temp", "true")) != "false")
    var hudShowChargeState by mutableStateOf(shortcut.getExtra("hud_show_charge_state", container.getExtra("hud_show_charge_state", "true")) != "false")
    var hudShowCpuClock by mutableStateOf(shortcut.getExtra("hud_show_cpu_clock", container.getExtra("hud_show_cpu_clock", "true")) != "false")
    var hudShowGpuTemp by mutableStateOf(shortcut.getExtra("hud_show_gpu_temp", container.getExtra("hud_show_gpu_temp", "true")) != "false")
    var hudShowGpuClock by mutableStateOf(shortcut.getExtra("hud_show_gpu_clock", container.getExtra("hud_show_gpu_clock", "true")) != "false")
    var hudShowLows by mutableStateOf(shortcut.getExtra("hud_show_lows", container.getExtra("hud_show_lows", "true")) != "false")
    var dxvkHud by mutableStateOf(!envValue(envVars, "DXVK_HUD").isNullOrBlank())
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseShortcutComponentsV2(shortcut.getExtra("wincomponents", container.getWinComponents())))
    }

    var revision by mutableIntStateOf(0)
    var installing by mutableStateOf<Set<String>>(emptySet())

    private fun save() = shortcut.saveData()

    fun extra(key: String, value: String?) {
        shortcut.putExtra(key, value)
        save()
    }

    fun saveRootScheduler(config: RootSchedulerConfig) {
        val existing = rootScheduler.extras()
        if (config.mode == RootThermalManager.MODE_INHERIT) {
            existing.keys.forEach { shortcut.putExtra(it, null) }
        } else {
            config.extras().forEach { (key, value) ->
                if (existing[key] != value) shortcut.putExtra(key, value)
            }
        }
        rootScheduler = readRootScheduler()
        save()
    }

    fun saveUpscaler(config: AdrenoUpscalerConfig) {
        if (upscalerMode != config.mode) shortcut.putExtra("fsr4NpuMode", config.mode)
        if (upscalerBackend != config.backend) shortcut.putExtra("fsr4NpuEngine", config.backend)
        if (upscalerPower != config.power) shortcut.putExtra("fsr4NpuPower", config.power)
        if (upscalerNpuSync != config.npuSync) shortcut.putExtra("fsr4NpuSync", config.npuSync)
        if (upscalerSharpness != config.sharpness) shortcut.putExtra("fsr4Sharpness", config.sharpness.toString())
        upscalerMode = config.mode
        upscalerBackend = config.backend
        upscalerPower = config.power
        upscalerNpuSync = config.npuSync
        upscalerSharpness = config.sharpness
        save()
    }

    fun hudMetricEnabled(index: Int): Boolean = when (index) {
        0 -> hudShowFps
        13 -> hudShowLows
        6 -> hudShowRenderer
        2 -> hudShowGpu
        8 -> hudShowGpuClock
        9 -> hudShowGpuTemp
        3 -> hudShowCpu
        10 -> hudShowCpuClock
        11 -> hudShowCpuTemp
        7 -> hudShowRam
        4 -> hudShowBattery || hudShowChargeState
        12 -> hudShowBatteryTemp
        14 -> hudShowGpuName
        else -> false
    }

    fun setHudMetric(index: Int, enabled: Boolean) {
        when (index) {
            0 -> { hudShowFps = enabled; extra("hud_show_fps", enabled.toString()) }
            13 -> { hudShowLows = enabled; extra("hud_show_lows", enabled.toString()) }
            6 -> { hudShowRenderer = enabled; extra("hud_show_renderer", enabled.toString()) }
            2 -> { hudShowGpu = enabled; extra("hud_show_gpu", enabled.toString()) }
            8 -> { hudShowGpuClock = enabled; extra("hud_show_gpu_clock", enabled.toString()) }
            9 -> { hudShowGpuTemp = enabled; extra("hud_show_gpu_temp", enabled.toString()) }
            3 -> { hudShowCpu = enabled; extra("hud_show_cpu", enabled.toString()) }
            10 -> { hudShowCpuClock = enabled; extra("hud_show_cpu_clock", enabled.toString()) }
            11 -> { hudShowCpuTemp = enabled; extra("hud_show_cpu_temp", enabled.toString()) }
            7 -> { hudShowRam = enabled; extra("hud_show_ram", enabled.toString()) }
            4 -> {
                hudShowBattery = enabled
                hudShowChargeState = enabled
                extra("hud_show_batt", enabled.toString())
                extra("hud_show_charge_state", enabled.toString())
            }
            12 -> { hudShowBatteryTemp = enabled; extra("hud_show_battery_temp", enabled.toString()) }
            14 -> { hudShowGpuName = enabled; extra("hud_show_gpu_name", enabled.toString()) }
        }
    }

    fun graphics(key: String, value: String) {
        saveGraphicsConfig(writeConfig(graphicsConfig, key, value, ';'))
    }

    fun saveGraphicsConfig(config: String) {
        graphicsConfig = config
        shortcut.putExtra("graphicsDriverConfig", graphicsConfig)
        shortcut.putExtra("rendererDriverFollowsVulkan", if (rendererDriverFollowsVulkan) "1" else "0")
        save()
    }

    fun selectVulkanDriver(value: String, rendererDriverIds: Set<String>, pairedWrapper: String? = null) {
        if (rendererDriverFollowsVulkan) {
            rendererDriverIds.firstOrNull { it.equals(value, true) }?.let { rendererDriver = it }
        }
        driverVersion = value
        if (pairedWrapper == null) graphics("version", value)
        else {
            val paired = fristOneRrGraphicsConfig(writeConfig(graphicsConfig, "version", value, ';'), pairedWrapper)
            saveGraphicsConfig(paired)
        }
        if (rendererDriverFollowsVulkan) saveRenderer()
    }

    fun syncRendererDriver(rendererDriverIds: Set<String>) {
        if (rendererDriverFollowsVulkan) {
            rendererDriverIds.firstOrNull { it.equals(driverVersion, true) }?.let {
                if (rendererDriver != it) {
                    rendererDriver = it
                    saveRenderer()
                }
            }
        }
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
        shortcut.putExtra("dxwrapperConfig", wrapperConfig)
        save()
    }

    fun setEnvironment(raw: String) {
        if (autoMesaGlVersionOverride && envValue(raw, "MESA_GL_VERSION_OVERRIDE") != "3.3") {
            autoMesaGlVersionOverride = false
            shortcut.putExtra("autoMesaGlVersionOverride", "0")
        }
        envVars = raw
        dxvkHud = !envValue(raw, "DXVK_HUD").isNullOrBlank()
        shortcut.putExtra("envVars", raw.ifBlank { null })
        save()
    }

    fun selectGraphicsDriver(value: String) {
        graphicsDriver = value
        shortcut.putExtra("graphicsDriver", value)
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
        shortcut.putExtra("autoMesaGlVersionOverride", if (autoMesaGlVersionOverride) "1" else "0")
        shortcut.putExtra("envVars", envVars.ifBlank { null })
        save()
    }

    fun syncOpenGlEnvironment() {
        if (graphicsDriver.equals("freedreno", true) &&
            envValue(envVars, "MESA_GL_VERSION_OVERRIDE").isNullOrBlank()
        ) {
            envVars = envPut(envVars, "MESA_GL_VERSION_OVERRIDE", "3.3")
            autoMesaGlVersionOverride = true
            shortcut.putExtra("autoMesaGlVersionOverride", "1")
            shortcut.putExtra("envVars", envVars)
            save()
        }
    }

    fun updateDxvkHud(enabled: Boolean) {
        dxvkHud = enabled
        setEnvironment(envPut(envVars, "DXVK_HUD", if (enabled) "fps,devinfo,gpuload,version" else null))
    }

    fun saveRenderer() {
        shortcut.setRendererNative(renderer == "EGL")
        shortcut.setUseDisplayX(renderer == "DisplayX")
        shortcut.setRendererPresentMode(presentMode)
        shortcut.setRendererDriverId(rendererDriver)
        shortcut.putExtra("rendererDriverFollowsVulkan", if (rendererDriverFollowsVulkan) "1" else "0")
        shortcut.setRendererFilterMode(filterMode)
        shortcut.setTrueDisplayX(trueDisplayX)
        shortcut.setDisplayXPerformanceMode(displayXPerformanceMode)
        shortcut.setDisplayXPresentAtRefreshRate(displayXPresentAtRefreshRate)
        save()
    }

    fun chooseColorOrder(format: String) {
        surfaceFormat = format
        shortcut.setSurfaceFormat(format)
        save()
    }

    fun saveInput() {
        inputType = 0
        if (xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        shortcut.putExtra("inputType", inputType.toString())
        shortcut.putExtra("exclusiveXInput", if (exclusive) "1" else "0")
        save()
    }

    fun saveCpuAffinity() {
        shortcut.putExtra("cpuList", cpu64.indices.filter { cpu64[it] }.joinToString(","))
        shortcut.putExtra("cpuListWoW64", cpu32.indices.filter { cpu32[it] }.joinToString(","))
        save()
    }

    fun saveCpuTopology() {
        shortcut.putExtra("syncCpuTopology", if (syncCpu) "1" else "0")
        save()
    }

    fun saveComponents() {
        shortcut.putExtra("wincomponents", shortcutComponentRowsV2.joinToString(",") { (key, _) -> "$key=${components[key] ?: 0}" })
        save()
    }
}

@Composable
internal fun ShortcutEditorV2(
    fragment: Fragment,
    shortcut: Shortcut,
    onShortcutChanged: (Shortcut) -> Unit,
    onEditorClosed: () -> Unit,
    close: () -> Unit
) {
    val context = fragment.requireContext()
    val wineContents = remember(context) { com.winlator.cmod.contents.ContentsManager(context).apply { syncContents() } }
    val initialName = remember(shortcut.recordId, shortcut.file.path) {
        GameMetadata.displayName(context, shortcut).text
    }
    val nameInput = rememberSaveable(shortcut.recordId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialName, TextRange(initialName.length)))
    }
    val state = remember(shortcut.recordId) {
        OpenGLDriverDefaults.initialize(context, shortcut.container)
        shortcut.pinWineVersion()
        val arm64 = com.winlator.cmod.core.WineInfo.installedRuntime(context, wineContents, shortcut.wineVersion)?.isArm64EC
            ?: shortcut.wineVersion.contains("arm64ec", true)
        ShortcutEditorStateV2(shortcut, initialName, nameInput, arm64)
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(shortcut.file.path) {
        state.syncOpenGlEnvironment()
    }
    val manager = remember { ContainerManager(context) }
    val containers = remember { manager.containers.toList() }

    var wineRevision by remember { mutableIntStateOf(0) }
    val runtimeOptions by produceState<List<WineRuntimeOption>>(emptyList(), wineRevision) {
        // Saved data first (instant, offline), then refresh from the network in the background.
        value = loadWineRuntimeOptions(context, allowNetwork = false)
        value = loadWineRuntimeOptions(context)
    }
    fun selectWineRuntime(id: String) {
        val wine = com.winlator.cmod.core.WineInfo.installedRuntime(context, wineContents, id)
        if (wine == null) {
            Toast.makeText(context, uiStr(R.string.l_ed_selected_wine_proton_is_not_installed), Toast.LENGTH_LONG).show()
            return
        }
        if (wine.isArm64EC != state.arm64) {
            state.emulator = if (wine.isArm64EC) "FEXCore" else "Box64"
            state.boxVersion = if (wine.isArm64EC) DefaultVersion.WOWBOX64 else DefaultVersion.BOX64
            state.shortcut.putExtra("emulator", state.emulator)
            state.shortcut.putExtra("box64Version", state.boxVersion)
        } else if (Cross86Runtime.selected(state.emulator) && !Cross86Runtime.supported(id)) {
            state.emulator = "FEXCore"
            state.extra("emulator", state.emulator)
        }
        state.arm64 = wine.isArm64EC
        state.wineVersion = id
        state.extra(Shortcut.WINE_VERSION, id)
    }

    fun installWine(option: WineRuntimeOption) {
        val key = "wine:${option.id}"
        if (key in state.installing) return
        state.installing = state.installing + key
        scope.launch {
            try {
                val installed = installWineRuntimeComponent(context, option)
                if (installed == null) {
                    Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, option.label), Toast.LENGTH_LONG).show()
                } else {
                    wineContents.syncContents()
                    selectWineRuntime(installed)
                    wineRevision++
                }
            } finally {
                state.installing = state.installing - key
            }
        }
    }
    fun environmentLabel(container: Container): String = container.name

    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val localeEntries = remember { listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList() }
    val soundFonts = remember { loadShortcutSoundFontsV2(context) }
    val fexPresets = remember { FEXCorePresetManager.getPresets(context).associate { it.id to it.name } }
    val boxPresets = remember { Box64PresetManager.getPresets("box64", context).associate { it.id to it.name } }
    val catalog by produceState<SettingsCatalog?>(null, state.arm64, state.revision, state.dxvkVersion, state.vkd3dVersion, state.driverVersion, DriverSources.revision.intValue, ContentFileImport.revision.intValue) {
        // Saved data first (instant, offline), then refresh from the network in the background.
        value = loadSettingsCatalog(
            context, state.arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion,
            allowNetwork = false
        )
        value = loadSettingsCatalog(
            context, state.arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        )
    }
    LaunchedEffect(catalog?.rendererDrivers, state.driverVersion) {
        state.syncRendererDriver(catalog?.rendererDrivers?.keys.orEmpty())
    }

    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in state.installing) return
        state.installing = state.installing + key
        scope.launch {
            val installed = installRuntimeComponent(context, type, version)
            state.installing = state.installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, version), Toast.LENGTH_SHORT).show()
            else {
                done(installed)
                state.revision++
            }
        }
    }

    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in state.installing) return
        state.installing = state.installing + key
        scope.launch {
            val installed = installAdrenoDriver(context, option)
            state.installing = state.installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.l_ed_unable_to_install_1_s, option.label), Toast.LENGTH_SHORT).show()
            else {
                state.selectVulkanDriver(installed, catalog?.rendererDrivers?.keys.orEmpty())
                state.revision++
            }
        }
    }

    var finishing by remember { mutableStateOf(false) }
    fun closeEditor(beforeClose: (() -> Boolean)? = null): Boolean {
        if (finishing) return false
        finishing = true
        var renamed = false
        val requestedName = state.nameInput.text
        if (requestedName != state.initialName) {
            val result = try {
                ShortcutRenamer.rename(context, state.shortcut, requestedName)
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(R.string.shortcut_rename_failed), Toast.LENGTH_LONG).show()
                finishing = false
                return false
            }
            if (!result.succeeded()) {
                val message = when (result.status) {
                    ShortcutRenamer.Status.NAME_TAKEN -> R.string.shortcut_name_already_exists
                    ShortcutRenamer.Status.INVALID_NAME -> R.string.shortcut_name_invalid
                    else -> R.string.shortcut_rename_failed
                }
                Toast.makeText(context, context.getString(message), Toast.LENGTH_LONG).show()
                finishing = false
                return false
            }
            if (result.status == ShortcutRenamer.Status.RENAMED) {
                state.shortcut = result.shortcut
                renamed = true
                onShortcutChanged(result.shortcut)
            }
            val savedName = result.shortcut.desktopName.ifBlank { result.shortcut.name }
            state.initialName = savedName
            if (savedName != requestedName) {
                state.nameInput = TextFieldValue(savedName, TextRange(savedName.length))
            }
        }
        if (beforeClose != null && !beforeClose()) {
            finishing = false
            return false
        }
        if (!renamed && beforeClose == null) onEditorClosed()
        close()
        return true
    }

    fun enterContainer() {
        val activity = fragment.requireActivity()
        if (!XrActivity.isEnabled(context)) {
            activity.startActivity(Intent(activity, XServerDisplayActivity::class.java).putExtra("container_id", state.container.id))
        } else {
            XrActivity.openIntent(activity, state.container.id, null)
        }
    }

    fun createContainer() {
        context.startActivity(Intent(context, ContainersSettingsActivity::class.java))
    }

    fun changeContainer(targetId: Int) {
        val target = containers.firstOrNull { it.id == targetId } ?: return
        if (target.id == state.container.id) return
        closeEditor {
            if (!state.shortcut.cloneToContainer(target)) return@closeEditor false
            Toast.makeText(context, uiStr(R.string.l_ed_shortcut_copied_to_1_s, target.name), Toast.LENGTH_SHORT).show()
            if (fragment is ShortcutsFragment) fragment.loadShortcutsList()
            true
        }
    }

    var category by remember { mutableStateOf("General") }
    val categories = editorCategories
    val landscape = rememberEditorLandscape()
    var settingsPaneBounds by remember(landscape) { mutableStateOf<Rect?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text(state.nameInput.text, useOutline = false, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = { closeEditor() }) { Icon(Icons.Outlined.ArrowBack, null) } },
                actions = {
                    CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                        GlossaryButton()
                    }
                }
            )
        }
    ) { padding ->
        BackHandler(enabled = true) { closeEditor() }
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
                                uiStr(R.string.l_ed_shortcut_settings),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                        items(categories) { item ->
                            EditorCategoryTile(item, category == item) { category = item }
                        }
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight()
                        .onGloballyPositioned { settingsPaneBounds = it.boundsInWindow() },
                    contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(category) {
                        CompositionLocalProvider(LocalSettingsPaneBounds provides settingsPaneBounds) {
                            ShortcutCategoryV2(
                                category, state, catalog, graphicsEntries, audioEntries,
                                wrapperEntries, localeEntries, soundFonts, fexPresets, boxPresets,
                                containers, ::environmentLabel, ::changeContainer, ::createContainer, ::enterContainer,
                                runtimeOptions, ::installWine, ::selectWineRuntime, ::installRuntime, ::installDriver,
                                onShortcutChanged, context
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
                    items(categories) { item ->
                        EditorCategoryTile(item, category == item) { category = item }
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(category) {
                        ShortcutCategoryV2(
                            category, state, catalog, graphicsEntries, audioEntries,
                            wrapperEntries, localeEntries, soundFonts, fexPresets, boxPresets,
                            containers, ::environmentLabel, ::changeContainer, ::createContainer, ::enterContainer,
                            runtimeOptions, ::installWine, ::selectWineRuntime, ::installRuntime, ::installDriver,
                            onShortcutChanged, context
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutCategoryV2(
    category: String,
    s: ShortcutEditorStateV2,
    catalog: SettingsCatalog?,
    graphicsEntries: List<String>,
    audioEntries: List<String>,
    wrapperEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    fexPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    containers: List<Container>,
    environmentLabel: (Container) -> String,
    changeContainer: (Int) -> Unit,
    createContainer: () -> Unit,
    enterContainer: () -> Unit,
    wineRuntimes: List<WineRuntimeOption>,
    installWine: (WineRuntimeOption) -> Unit,
    selectWine: (String) -> Unit,
    installRuntime: (String, String, (String) -> Unit) -> Unit,
    installDriver: (DriverOption) -> Unit,
    onShortcutChanged: (Shortcut) -> Unit,
    context: Context
) {
    when (category) {
        "General" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                OutlinedTextField(
                    value = s.nameInput,
                    onValueChange = { s.nameInput = it },
                    label = { Text(uiStr(R.string.l_lbl_name)) },
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }
            ExecutableCard(s, onShortcutChanged)
            ExecArgumentsEditorV2(s.execArgs) {
                s.execArgs = it; s.extra("execArgs", it.ifBlank { null })
            }
            SettingsCard {
                SettingWineRuntimeChoice("Wine / Proton", s.wineVersion, wineRuntimes, s.installing, installWine, onSelected = selectWine)
            }
            SettingsCard {
                val currentLabel = environmentLabel(s.container)
                if (containers.size > 1) {
                    val labels = containers.associate { it.id to environmentLabel(it) }
                    SettingChoice("Environment", currentLabel, labels.values.toList(), showHelp = false) { selected ->
                        labels.entries.firstOrNull { it.value == selected }?.key?.let(changeContainer)
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(uiStr(R.string.l_lbl_environment), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(currentLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        }
                        IconButton(onClick = createContainer) { Icon(Icons.Outlined.Add, uiStr(R.string.l_ed_create_container)) }
                    }
                }
                SettingsDivider()
                Button(
                    onClick = enterContainer,
                    modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.size(7.dp))
                    Text(uiStr(R.string.l_lib_enter_container))
                }
            }
            SettingsCard {
                // 0 off, 2 YurNLator HUD, 3 MangoHud, 4 Bannerlator styles (the classic HUD, 1, opens the YurNLator one).
                val hudOff = uiStr(R.string.l_hud_mode_off)
                val hudYurNLator = uiStr(R.string.l_hud_mode_yurnlator)
                val hudBannerlator = uiStr(R.string.l_hud_mode_bannerlator)
                val hudMangoHud = uiStr(R.string.l_hud_mode_mangohud)
                val hudEntries = listOf(hudOff, hudYurNLator, hudBannerlator, hudMangoHud)
                val hudLabel = when (s.winlatorHudMode) { 0 -> hudOff; 3 -> hudMangoHud; 4 -> hudBannerlator; else -> hudYurNLator }
                SettingChoice("Performance HUD", hudLabel, hudEntries) {
                    s.winlatorHudMode = when (it) { hudMangoHud -> 3; hudBannerlator -> 4; hudYurNLator -> 2; else -> 0 }
                    s.extra("hudMode", s.winlatorHudMode.toString())
                }
                SettingsDivider()
                ExpandSettings(s.winlatorHudMode in 1..2) {
                    CollapsibleHudMetricTiles(
                        isOn = { index -> s.hudMetricEnabled(index) },
                        onToggle = s::setHudMetric
                    )
                    SettingsDivider()
                }
                // Loaded hidden with the game, so the quick menu can switch MangoHud on any time (a small cost).
                SettingToggle("Keep MangoHud ready", s.mangoPreload) { s.mangoPreload = it; s.extra("mangohudPreload", if (it) "1" else "0") }
                SettingsDivider()
                SettingToggle("DXVK HUD", s.dxvkHud) { s.updateDxvkHud(it) }
            }
            ShortcutLogs(s)
            SettingsCard {
                val locale = localeDisplayValue(s.lcAll)
                SettingChoice("Locale (LC_ALL)", locale, localeEntries) {
                    s.lcAll = normalizeLocaleValue(it)
                    s.extra("lc_all", s.lcAll.ifBlank { null })
                }
                SettingsDivider()
                SettingMappedChoice("Game language",
                    s.gameLang, linkedMapOf("" to "Don't change") + com.winlator.cmod.session.GameLanguage.LANGUAGES.mapValues { it.value.third }) {
                    s.gameLang = it; s.extra(com.winlator.cmod.session.GameLanguage.KEY, it.ifEmpty { null })
                }
            }
            SettingsCard {
                SettingChoice("Audio Driver", audioEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.audio, true) } ?: s.audio, audioEntries) {
                    s.audio = StringUtils.parseIdentifier(it); s.extra("audioDriver", s.audio)
                }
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
                        s.extra("oboeProfile", s.oboeProfile)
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
                        s.extra("oboeApi", s.oboeApi)
                    }
                }
                SettingsDivider()
                val sound = s.midiSoundFont.ifBlank { "Disabled" }
                SettingChoice("MIDI SoundFont", sound, soundFonts) {
                    s.midiSoundFont = if (it == "Disabled") "" else it; s.extra("midiSoundFont", s.midiSoundFont.ifBlank { null })
                }
            }
            SettingsCard {
                SettingToggle("Fullscreen Stretched", s.fullscreen) {
                    s.fullscreen = it; s.extra("fullscreenStretched", if (it) "1" else null)
                }
            }
            ShortcutDriveLettersEditorV2(s.container)
        }

        "Video" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                ResolutionSetting(s.screen) {
                    s.screen = it
                    s.extra("screenSize", it)
                }
                SettingsDivider()
                com.winlator.cmod.ui.settings.ShaderSettings(s.shaderProfile, true) {
                    s.shaderProfile = it
                    s.extra("shaderProfile", it.ifEmpty { null })
                }
                SettingsDivider()
                com.winlator.cmod.ui.settings.PreloadSetting(s.preload, true) {
                    s.preload = it
                    s.extra("preload", it.ifEmpty { null })
                }
                SettingsDivider()
                SettingMappedChoice("Display backend", s.displayBackend,
                    linkedMapOf("" to "Container default", "x11" to "X11", "xplus" to "X++", "wayland" to "Wayland (experimental)"), inline = true) {
                    s.displayBackend = it; s.extra("displayBackend", it)
                }
                if (s.displayBackend == "wayland") Text(
                    uiStr(R.string.l_ed_needs_a_bannerlator_proton_layer_with),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
                SettingsDivider()
                SettingChoice("Renderer", s.renderer, listOf("Vulkan", "EGL", "DisplayX"), inline = true) {
                    s.renderer = it
                    if (it == "EGL" && s.filterMode > 1) s.filterMode = 0
                    s.saveRenderer()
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
                GpuNameSetting(s.gpuName) { s.gpuName = it; s.graphics("gpuName", it) }
                SettingsDivider()
                VideoMemoryLimitSetting(s.maxMemory) {
                    s.maxMemory = it; s.graphics("maxDeviceMemory", it)
                }
                BcnConfigurationSetting(context, s.graphicsConfig, onApply = s::saveGraphicsConfig)
            }
            AdrenoUpscalerSetting(
                context,
                AdrenoUpscalerConfig(s.upscalerMode, s.upscalerBackend, s.upscalerPower, s.upscalerNpuSync, s.upscalerSharpness),
                onApply = s::saveUpscaler
            )
            EditorAdvancedCard {
                ColorOrderSetting(s.surfaceFormat, s::chooseColorOrder)
                SettingsDivider()
                if (s.renderer == "DisplayX") {
                    SettingToggle("Bypass X11", s.trueDisplayX) {
                        s.trueDisplayX = it
                        s.saveRenderer()
                    }
                    SettingsDivider()
                    SettingToggle("Performance mode", s.displayXPerformanceMode) {
                        s.displayXPerformanceMode = it
                        s.saveRenderer()
                    }
                    SettingsDivider()
                    SettingToggle("Present at refresh rate", s.displayXPresentAtRefreshRate) {
                        s.displayXPresentAtRefreshRate = it
                        s.saveRenderer()
                    }
                } else {
                    val filters = if (s.renderer == "EGL") listOf("Bilinear", "Nearest neighbor")
                    else listOf("Bilinear", "Nearest neighbor", "Snapdragon Super Resolution", "AMD FidelityFX Super Resolution", "Lanczos 2 (16-tap)")
                    SettingChoice("Texture Filter", filters.getOrElse(s.filterMode) { filters.first() }, filters) {
                        s.filterMode = filters.indexOf(it).coerceAtLeast(0)
                        s.saveRenderer()
                    }
                }
                catalog?.let { c ->
                    SettingsDivider()
                    RendererDriverChoice(s.rendererDriver, c) {
                        s.rendererDriver = it
                        s.rendererDriverFollowsVulkan = it.equals(s.driverVersion, true)
                        s.saveRenderer()
                    }
                }
                if (isTurnipDriver(s.driverVersion)) {
                    SettingsDivider()
                    SettingChoice("Rendering Mode", turnipRenderingMode(s.envVars, s.container.envVars), turnipRenderingModes) {
                        s.setEnvironment(withTurnipRenderingMode(s.envVars, it, s.container.envVars))
                    }
                }
                SettingsDivider()
                ShortcutVulkanExtensionsV2(context, s.driverVersion, s.blacklistedExtensions) {
                    s.blacklistedExtensions = it; s.graphics("blacklistedExtensions", it)
                }
                VulkanExtensionsUsageHint()
                SettingsDivider()
                SettingChoice("Driver Present Mode", s.graphicsPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) {
                    s.graphicsPresentMode = it; s.graphics("presentMode", it)
                }
                SettingsDivider()
                SettingToggle("Sync Frame", s.syncFrame) { s.syncFrame = it; s.graphics("syncFrame", if (it) "1" else "0") }
                SettingsDivider()
                SettingToggle("Disable Present Wait", s.disablePresentWait) { s.disablePresentWait = it; s.graphics("disablePresentWait", if (it) "1" else "0") }
                SettingsDivider()
                SettingChoice("Resource Type", s.resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) { s.resourceType = it; s.graphics("resourceType", it) }
                if (s.renderer == "Vulkan") {
                    SettingsDivider()
                    SettingChoice("Present Mode", s.presentMode, listOf("fifo", "mailbox"), inline = true) {
                        s.presentMode = it
                        s.saveRenderer()
                    }
                }
            }
        }

        "Compatibility" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (com.winlator.cmod.BuildConfig.DEV_FEATURES) UnhobbleXSetting(s.shortcut)
            DriverSection("Драйвер и обёртка Vulkan", "Vulkan driver and wrapper")
            SettingsCard {
                DriverAndWrapperSettings(
                    driver = s.driverVersion,
                    wrapper = readConfig(s.graphicsConfig, "wrapper", ';'),
                    bcnEmulation = readConfig(s.graphicsConfig, "bcnEmulation", ';'),
                    catalog = catalog,
                    installing = s.installing,
                    onInstallDriver = installDriver,
                    onDriverSelected = { s.selectVulkanDriver(it, catalog?.rendererDrivers?.keys.orEmpty()) },
                    onWrapperSelected = { s.graphics("wrapper", it) },
                    onPairSelected = { s.selectVulkanDriver(it.driver, catalog?.rendererDrivers?.keys.orEmpty(), it.wrapper) },
                )
            }
            DriverSection("DirectX и DirectDraw", "DirectX and DirectDraw")
            SettingsCard {
                val shown = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.wrapper, true) } ?: s.wrapper
                SettingChoice("DX Wrapper", shown, wrapperEntries) { s.wrapper = StringUtils.parseIdentifier(it); s.extra("dxwrapper", s.wrapper) }
                if (s.wrapper.contains("dxvk", true)) {
                    SettingsDivider()
                    DxvkConfigurationSetting(
                        s.wrapperConfig, s.dxvkVersion, s.vkd3dVersion, catalog, s.installing, installRuntime,
                        onApply = { updated ->
                            s.wrapperConfig = updated
                            s.extra("dxwrapperConfig", updated)
                        }
                    )
                    SettingsDivider()
                    SettingChoice("DDraw Wrapper", s.ddrawWrapper, listOf("none", "wined3d", "cnc-ddraw", "dd7to9", "d7vk")) { s.ddrawWrapper = it; s.wrapperValue("ddrawrapper", it) }
                } else {
                    WineD3dAdvancedSettings(s.wrapperConfig, s::wrapperValue)
                }
            }
            DriverSection("Эмулятор и профиль процессора", "CPU emulator and preset")
            SettingsCard {
                if (s.arm64) {
                    SettingArm64Translator(s.wineVersion, s.emulator) {
                        s.emulator = it
                        s.extra("emulator", if (it == "WOWBox64") "Box64" else it)
                    }
                }
                if (s.arm64 && Cross86Runtime.selected(s.emulator)) {
                    SettingsDivider()
                    SettingPresetChoice(uiStr(R.string.l_cross86_preset), PresetKind.CROSS86, s.crossPreset,
                        "game-${s.container.id}-${s.shortcut.name}", crossRevision = Cross86Runtime.revision(s.emulator)) {
                        s.crossPreset = it
                        s.extra("cross86Preset", it)
                    }
                } else if (s.arm64) {
                    catalog?.let { c ->
                        SettingsDivider()
                        SettingInstallChoice("FEXCore Version", s.fexVersion, c.fex, s.installing, "FEXCore",
                            { v -> installRuntime("FEXCore", v) { installed -> s.fexVersion = installed; s.extra("fexcoreVersion", installed) } }) {
                            s.fexVersion = it; s.extra("fexcoreVersion", it)
                        }
                    }
                    SettingsDivider()
                    SettingPresetChoice("FEXCore Preset", PresetKind.FEXCORE, s.fexPreset, "game-${s.shortcut.name}") { s.fexPreset = it; s.extra("fexcorePreset", it) }
                }
                if (s.arm64) {
                    val cross = Cross86Runtime.selected(s.emulator)
                    val key = if (cross) AvxMode.CROSS else AvxMode.FEX
                    AvxSetting(cross, if (cross) s.crossAvx else s.fexAvx, s.container.getExtra(key, AvxMode.AUTO)) {
                        if (cross) s.crossAvx = it else s.fexAvx = it
                        s.extra(key, it.takeUnless { value -> value == AvxMode.INHERIT })
                    }
                }
                if (!s.arm64 || s.emulator == "WOWBox64") {
                    catalog?.let { c ->
                        val versionCatalog = if (s.arm64) c.wow else c.box
                        val type = if (s.arm64) "WOWBox64" else "Box64"
                        if (s.arm64) SettingsDivider()
                        SettingInstallChoice("$type Version", s.boxVersion, versionCatalog, s.installing, type,
                            { v -> installRuntime(type, v) { installed -> s.boxVersion = installed; s.extra("box64Version", installed) } }) {
                            s.boxVersion = it; s.extra("box64Version", it)
                        }
                    }
                    SettingsDivider()
                    SettingPresetChoice(if (s.arm64) "WOWBox64 Preset" else "Box64 Preset", PresetKind.BOX64, s.boxPreset, "game-${s.shortcut.name}") { s.boxPreset = it; s.extra("box64Preset", it) }
                }
            }
            RootSchedulerSetting(context, s.rootScheduler, allowInherit = true, onApply = s::saveRootScheduler)
            SettingsCard {
                SettingToggle("Sync CPU Topology", s.syncCpu) { s.syncCpu = it; s.saveCpuTopology() }
                if (GPUInformation.isAdrenoGPU(context)) {
                    SettingsDivider()
                    SettingToggle("Force SSBS (CPU speed fix, arm64ec)", s.forceSsbs) {
                        s.forceSsbs = it
                        s.extra("forceSsbs", if (it) "1" else "0")
                    }
                }
                SettingsDivider()
                CpuAffinitySelectors(
                    s.cpu64, s.cpu32,
                    on64Change = { values ->
                        values.forEachIndexed { index, checked -> s.cpu64[index] = checked }
                        s.saveCpuAffinity()
                    },
                    on32Change = { values ->
                        values.forEachIndexed { index, checked -> s.cpu32[index] = checked }
                        s.saveCpuAffinity()
                    }
                )
            }
            GameFolderDllPreference(s.envVars, s.container.envVars, s.shortcut, s::setEnvironment)
        }

        "Input" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                SettingMappedChoice("Gamepad API", s.padApi, linkedMapOf("" to "As container", "auto" to "Auto", "xinput" to "XInput", "both" to "XInput + DirectInput", "pc" to "PC (keyboard + mouse)"),
                    summary = if (s.padApi == "both" && s.disableXInput) "DInput" else null) { s.choosePadApi(it) }
                if (com.winlator.cmod.session.GamepadApi.mode(s.container, s.shortcut) == com.winlator.cmod.session.GamepadApi.PC || s.padApi == com.winlator.cmod.session.GamepadApi.PC)
                    com.winlator.cmod.ui.settings.PcStickSpeedSetting(com.winlator.cmod.inputcontrols.PcInput.speed(s.container, s.shortcut)) {
                        com.winlator.cmod.inputcontrols.PcInput.save(s.container, s.shortcut, it)
                    }
                SettingsDivider()
                com.winlator.cmod.ui.settings.ControlsLayoutSetting(s.layoutEditor, s.controlsProfile, s.container.getExtra("controlsProfile", "3")) {
                    s.controlsProfile = it
                    s.extra("controlsProfile", it.takeIf { id -> id.isNotEmpty() })
                }
                SettingsDivider()
                SettingToggle("Disable XInput", s.disableXInput) { s.disableXInput = it; s.extra("disableXinput", if (it) "1" else null) }
                SettingsDivider()
                SettingToggle("Relative Mouse", s.relativeMouse) { s.relativeMouse = it; s.extra("enableRelativeMouse", if (it) "1" else null) }
                SettingsDivider()
                SettingToggle("Disable Mouse", s.disableMouse) { s.disableMouse = it; s.extra("disableMouse", if (it) "1" else null) }
                SettingsDivider()
                SettingToggle("Simulated Touchscreen", s.simulatedTouch) { s.simulatedTouch = it; s.extra("simTouchScreen", if (it) "1" else "0") }
            }
        }

        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                val startupEntries = listOf(
                    "Normal (Load all services)",
                    "Essential (Load only essential services)",
                    "Aggressive (Stop services on startup)"
                )
                SettingChoice("Startup Selection", startupEntries[s.startup], startupEntries) {
                    s.startup = startupEntries.indexOf(it).coerceAtLeast(0); s.extra("startupSelection", s.startup.toString())
                }
                SettingsDivider()
                SettingSyncChoice(s.envVars, note = uiStr(R.string.l_ed_for_this_game_only)) { s.setEnvironment(it) }
            }
            SettingsCard {
                SettingChoice("Sharpness Effect", s.sharpnessEffect, listOf("None", "CAS", "DLS")) {
                    s.sharpnessEffect = it; s.extra("sharpnessEffect", it)
                }
                SettingsDivider()
                SharpnessSliderV2("Sharpness Level", s.sharpnessLevel) {
                    s.sharpnessLevel = it; s.extra("sharpnessLevel", it)
                }
                SettingsDivider()
                SharpnessSliderV2("Sharpness Denoise", s.sharpnessDenoise) {
                    s.sharpnessDenoise = it; s.extra("sharpnessDenoise", it)
                }
            }
            EnvironmentVariablesEditor(
                s.envVars,
                onChanged = s::setEnvironment,
                fexDiskCacheDefault = fexDiskCacheDefault(context, s.fexVersion.takeIf { s.arm64 }, s.fexPreset, s.container.envVars)
            )
            ProgramDllOverridesCard(s.shortcut)
            SettingsCard {
                shortcutComponentRowsV2.forEachIndexed { index, (key, label) ->
                    val entries = listOf("Builtin (Wine)", "Native (Windows)")
                    val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                    SettingChoice(label, selected, entries) {
                        s.components[key] = entries.indexOf(it).coerceAtLeast(0); s.saveComponents()
                    }
                    if (index != shortcutComponentRowsV2.lastIndex) SettingsDivider()
                }
            }
            run {
                var decoder by remember { mutableStateOf(s.shortcut.getExtra(MediaDecoder.KEY_BACKEND)) }
                var software by remember { mutableStateOf(s.shortcut.getExtra(MediaDecoder.KEY_SOFTWARE_DECODING)) }
                CodecsRows(decoder, software, true,
                    { decoder = it; s.extra(MediaDecoder.KEY_BACKEND, it.ifBlank { null }) },
                    { software = it; s.extra(MediaDecoder.KEY_SOFTWARE_DECODING, it.ifBlank { null }) })
            }
        }
    }
}

@Composable
private fun ShortcutLogs(s: ShortcutEditorStateV2) {
    val context = LocalContext.current
    val shortcut = s.shortcut
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    var mode by remember(shortcut) {
        mutableStateOf(shortcut.getExtra(SessionLogs.MODE, SessionLogs.OFF))
    }
    var custom by remember(shortcut) { mutableStateOf(SessionLogs.custom(prefs, shortcut)) }
    SessionLogSettings(mode, custom, uiStr(R.string.l_log_game), onModeChanged = {
        mode = it
        s.extra(SessionLogs.MODE, it)
    }, onCustomChanged = {
        custom = it
        it.shortcutExtras().forEach { (key, value) ->
            if (key != SessionLogs.MODE) s.extra(key, value)
        }
    })
}

@Composable
internal fun SharpnessSliderV2(label: String, value: String, onChanged: (String) -> Unit) {
    val numeric = value.toFloatOrNull()?.coerceIn(0f, 100f) ?: 100f
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(numeric.roundToInt().toString(), fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = numeric,
            onValueChange = { onChanged(it.roundToInt().coerceIn(0, 100).toString()) },
            valueRange = 0f..100f
        )
    }
}

/** Which program the entry starts, and a way to pick another (a launcher instead of the game…). */
@Composable
private fun ExecutableCard(s: ShortcutEditorStateV2, onShortcutChanged: (Shortcut) -> Unit) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    var exe by remember { mutableStateOf(ShortcutExe.current(s.shortcut)) }
    var shown by remember { mutableStateOf(exe?.let { ShortcutExe.windowsPath(s.container, it) } ?: s.shortcut.path.orEmpty().trim('"')) }
    SettingsCard {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.l_sc_executable), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(shown.substringAfterLast('\\').substringAfterLast('/'), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = { picking = true }) { Text(uiStr(R.string.l_sc_change)) }
        }
    }
    if (picking) ExePickerDialog(s.container, exe, onPick = { f ->
        picking = false
        val updated = ShortcutExe.change(s.shortcut, f)
        if (updated != null) {
            s.shortcut = updated
            exe = f
            shown = ShortcutExe.windowsPath(s.container, f)
            onShortcutChanged(updated)
            android.widget.Toast.makeText(context, uiStr(R.string.l_sc_exe_changed, f.name), android.widget.Toast.LENGTH_SHORT).show()
        } else android.widget.Toast.makeText(context, uiStr(R.string.shortcut_executable_save_failed), android.widget.Toast.LENGTH_LONG).show()
    }) { picking = false }
}

@Composable
private fun ExecArgumentsEditorV2(value: String, onChanged: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingsCard {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onChanged,
                label = { Text(uiStr(R.string.l_lbl_exec_arguments)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = MaterialTheme.shapes.medium
            )
            Box {
                TextButton(onClick = { open = true }) { Text("⋮", style = MaterialTheme.typography.headlineSmall) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    execArgumentPresetsV2.forEach { arg ->
                        DropdownMenuItem(
                            text = { Text(arg) },
                            onClick = {
                                if (!value.split(' ').contains(arg)) onChanged(listOf(value.trim(), arg).filter(String::isNotBlank).joinToString(" "))
                                open = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShortcutVulkanExtensionsV2(context: Context, driver: String, blacklisted: String, onChanged: (String) -> Unit) {
    val extensions = remember(driver) { runCatching { GPUInformation.enumerateExtensions(driver, context).toList().sorted() }.getOrDefault(emptyList()) }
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
        val selected = remember(blacklisted, open, extensions) { mutableStateListOf<String>().apply { addAll(extensions.filter { it !in disabled }) } }
        AppearanceAlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                ThemedTextButton(onClick = { onChanged(extensions.filterNot { it in selected }.joinToString(",")); open = false }) { Text(uiStr(R.string.l_ed_done)) }
            },
            dismissButton = { ThemedTextButton(onClick = { open = false }) { Text(uiStr(R.string.l_qm_cancel)) } },
            title = { Text(uiStr(R.string.l_ed_vulkan_extensions)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(extensions) { extension ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = extension in selected,
                                onCheckedChange = { checked -> if (checked) { if (extension !in selected) selected.add(extension) } else selected.remove(extension) }
                            )
                            Text(extension, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                        }
                    }
                }
            }
        )
    }
}

private fun loadShortcutSoundFontsV2(context: Context): List<String> {
    val result = linkedSetOf("Disabled", MidiManager.DEFAULT_SF2_FILE)
    MidiManager.getSoundFontDir(context).listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() }?.forEach { result.add(it.name) }
    return result.toList()
}

private fun parseShortcutComponentsV2(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    shortcutComponentRowsV2.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}
