package com.winlator.cmod.bench

import androidx.compose.foundation.layout.imePadding
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import android.content.Intent
import android.content.Context
import android.content.ContextWrapper
import android.app.Activity
import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Switch
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.winlator.cmod.ydc.DownloadControls
import com.winlator.cmod.ydc.YdcVulkan
import com.winlator.cmod.ydc.YdcWorkload
import com.winlator.cmod.ydc.YdcDialog
import com.winlator.cmod.ydc.YdcModel
import androidx.preference.PreferenceManager
import com.winlator.cmod.session.SessionLogs
import com.winlator.cmod.ui.settings.DriverOption
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.SettingSelection
import com.winlator.cmod.ui.settings.presetLabel
import com.winlator.cmod.ui.settings.selectionLabel
import com.winlator.cmod.ui.settings.SessionLogSettings
import com.winlator.cmod.container.Container
import com.winlator.cmod.session.GpuDeviceError
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.Cross86Presets
import com.winlator.cmod.fexcore.FEXCorePreset
import com.winlator.cmod.ui.settings.SettingPresetChoice
import com.winlator.cmod.ui.settings.PresetKind
import com.winlator.cmod.ui.settings.loadSettingsCatalog
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.components.ThemedChoiceChip
import com.winlator.cmod.ui.components.selectionTileBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The bundle finder tab (hidden developer option, rightmost in the bottom bar). */
class BenchFragment : Fragment() {
    private val ydc by viewModels<YdcModel>()
    private val state = mutableStateOf<BenchState?>(null)
    private val historyRevision = mutableStateOf(0)
    private val cooling = mutableStateOf<String?>(null)
    private val handler = Handler(Looper.getMainLooper())
    private var pendingLaunch: Runnable? = null
    private var coolSince = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, saved: Bundle?): View =
        ComposeView(requireContext()).apply {
            setContent { WinZTheme { BenchScreen(ydc, state, cooling, historyRevision.value, ::start, ::stop, ::reset) } }
        }

    override fun onResume() {
        super.onResume()
        // The toolbar is shared by all tabs; without this it keeps "Library".
        (activity as? androidx.appcompat.app.AppCompatActivity)?.supportActionBar?.title = uiStr(R.string.l_nav_benchmark)
        val ctx = context ?: return
        val more = Bench.onReturn(ctx)
        state.value = Bench.load(ctx)
        // The live Cube leaves BenchState unchanged, even when it records a GPU error.
        historyRevision.value++
        if (more) scheduleNext()
    }

    override fun onPause() {
        super.onPause()
        pendingLaunch?.let(handler::removeCallbacks)
        pendingLaunch = null
    }

    /**
     * Between runs: a few seconds for the last session's Wine processes to go, then the phone
     * cools down to where the series started (up to 1.5 min, 4 min in a confirmation series).
     */
    private fun scheduleNext(delay: Long = 4000) {
        pendingLaunch?.let(handler::removeCallbacks)
        val r = Runnable {
            pendingLaunch = null
            val a = activity ?: return@Runnable
            val s = Bench.load(a)
            val hot = s?.let { Bench.tooHot(a, it) }
            val limit = if (s?.long == true) 240_000L else 90_000L
            if (hot != null && s.running) {
                if (coolSince == 0L) coolSince = System.currentTimeMillis()
                if (System.currentTimeMillis() - coolSince < limit) {
                    cooling.value = uiStr(R.string.l_bench_cooling_down_1_s, hot)
                    scheduleNext(10_000)
                    return@Runnable
                }
            }
            coolSince = 0L
            cooling.value = null
            if (!Bench.launchNext(a)) state.value = Bench.load(a)
        }
        pendingLaunch = r
        handler.postDelayed(r, delay)
    }

    private fun start(containerId: Int, combos: List<Combo>, long: Boolean, wrapper: String, game: BenchGame?, logs: SessionLogs) {
        val ctx = context ?: return
        val runs = combos.map { if (it.vulkan) it.copy(reportId = System.currentTimeMillis()) else it }
        Bench.save(ctx, BenchState(containerId, runs, 0, running = true, awaiting = false, results = emptyList(),
            long = long, baseBattery = Bench.temperature(ctx), baseCpu = Bench.cpuTemp(), wrapper = wrapper, game = game, logs = logs))
        state.value = Bench.load(ctx)
        scheduleNext()
    }

    private fun stop() {
        val ctx = context ?: return
        pendingLaunch?.let(handler::removeCallbacks)
        pendingLaunch = null
        cooling.value = null
        coolSince = 0L
        Bench.stopSeries(ctx)
        state.value = Bench.load(ctx)
    }

    fun leaveBenchmark() {
        reset()
    }

    private fun reset() {
        val ctx = context ?: return
        pendingLaunch?.let(handler::removeCallbacks)
        pendingLaunch = null
        cooling.value = null
        coolSince = 0L
        Bench.clear(ctx)
        state.value = null
    }
}

private data class Choices(
    val drivers: List<DriverOption>,
    val dxvk: List<String>,
    val emulators: List<Pair<String, String>>, // emulator to version
    val vkd3d: List<String> = emptyList(),
)

// Build the initial rows from the selected container without waiting for disk I/O.
private fun Container.benchDefaults(): Choices {
    val driver = readConfig(graphicsDriverConfig, "version", ';')
    val translator = when {
        Cross86Runtime.selected(emulator) -> Cross86Runtime.EMULATOR to Cross86Runtime.revision(emulator).orEmpty()
        emulator.equals("FEXCore", true) -> "FEXCore" to getFEXCoreVersion().orEmpty()
        else -> "Box64" to getBox64Version().orEmpty()
    }
    return Choices(
        listOfNotNull(driver.takeIf { it.isNotBlank() }?.let { DriverOption(it, it, true) }),
        listOf(readConfig(getDXWrapperConfig(), "version", ',').ifBlank { "None" }),
        listOf(translator),
        listOf(readConfig(getDXWrapperConfig(), "vkd3dVersion", ',').ifBlank { "None" })
    )
}

private fun translatorLabelForUi(id: String, version: String): String = when (id) {
    "FEXCore" -> "FEX $version"
    "Box64" -> "Box64 $version"
    Cross86Runtime.EMULATOR -> "Cross86 $version"
    else -> "$id $version"
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BenchScreen(
    ydc: YdcModel,
    state: MutableState<BenchState?>,
    cooling: MutableState<String?>,
    historyRevision: Int,
    start: (Int, List<Combo>, Boolean, String, BenchGame?, SessionLogs) -> Unit,
    stop: () -> Unit,
    reset: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    var logMode by remember { mutableStateOf(SessionLogs.OFF) }
    var customLogs by remember { mutableStateOf(SessionLogs.custom(prefs, null)) }
    fun runLogs(): SessionLogs = when (logMode) {
        SessionLogs.CUSTOM -> customLogs
        SessionLogs.GLOBAL -> SessionLogs.global(prefs)
        else -> SessionLogs.DISABLED
    }
    val containers = remember { ContainerManager(context).containers.toList() }
    var container by remember { mutableStateOf<Container?>(containers.firstOrNull()) }
    val defaults = remember(container?.id) { container?.benchDefaults() }
    var choices by remember(container?.id) { mutableStateOf<Choices?>(null) }
    val chooseDriver = com.winlator.cmod.ui.settings.rememberPanVkChoice()
    val drivers = remember(container?.id) { mutableStateListOf<String>().apply { addAll(defaults?.drivers.orEmpty().map { it.id }) } }
    val dxvks = remember(container?.id) { mutableStateListOf<String>().apply { addAll(defaults?.dxvk.orEmpty()) } }
    val emus = remember(container?.id) { mutableStateListOf<Pair<String, String>>().apply { addAll(defaults?.emulators.orEmpty()) } }
    val vkd3ds = remember(container?.id) { mutableStateListOf<String>().apply { addAll(defaults?.vkd3d.orEmpty()) } }
    var fexPreset by remember(container?.id) { mutableStateOf("") }
    var crossPreset by remember(container?.id) { mutableStateOf("") }
    val crossName = Cross86Presets.builtins[crossPreset] ?: crossPreset
    var boxPreset by remember(container?.id) { mutableStateOf("") }
    var testOptionsOpen by remember { mutableStateOf(false) }
    var containerOpen by remember { mutableStateOf(false) }
    var driversOpen by remember { mutableStateOf(false) }
    var wrappersOpen by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var emulatorsOpen by remember { mutableStateOf(false) }
    var presetsOpen by remember { mutableStateOf(false) }
    var conflictsOpen by remember { mutableStateOf(false) }
    val arm64 = container?.wineVersion.orEmpty().contains("arm64ec", true)
    val fexPresets = remember(context, container?.id) {
        FEXCorePresetManager.getPresets(context).associate { it.id to it.name }
    }
    val boxPresets = remember(context, container?.id) {
        Box64PresetManager.getPresets("box64", context).associate { it.id to it.name }
    }
    val wrappers = remember { mutableStateListOf<String>() }  // "" = the container's
    val freqs = remember { mutableStateListOf<String>() }
    var rootTick by remember { mutableStateOf(0) }
    val rootState by com.winlator.cmod.perf.RootManager.state.collectAsState()
    val freqOptions by androidx.compose.runtime.produceState<List<Pair<String, String>>>(emptyList(), rootTick) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (!com.winlator.cmod.perf.RootManager.isGranted) runCatching { com.winlator.cmod.perf.RootManager.probe() }
                if (!com.winlator.cmod.perf.RootManager.isGranted && RootMode.enabled(context))
                    runCatching { com.winlator.cmod.perf.RootManager.ensureGrantedBlocking() }
                if (!com.winlator.cmod.BuildConfig.DEV_FEATURES || !com.winlator.cmod.perf.RootManager.isGranted) emptyList()
                else Bench.freqVariants(com.winlator.cmod.perf.FreqTuner.clusters(), com.winlator.cmod.perf.FreqTuner.gpu())
            }.getOrDefault(emptyList())
        }
    }
    var conflicts by remember { mutableStateOf(Bench.conflicts(context)) }
    var testMode by remember { mutableStateOf("yurnbench") }
    val gameMode = testMode == "game"
    val aioMode = testMode == "bannerlator"
    val vkMode = testMode == Combo.VULKAN
    var pressureLimit by remember { mutableStateOf(8192) }
    var graphicsLimit by remember { mutableStateOf(2048) }
    var bcFormat by remember { mutableStateOf(0) }
    var workload by remember { mutableStateOf(YdcWorkload.COMPUTE) }
    val single = aioMode || vkMode
    LaunchedEffect(vkMode) { if (vkMode) ydc.checkVulkan() }
    var advancedOpen by remember { mutableStateOf(false) }
    val maliProfile = com.winlator.cmod.core.MaliCompat.active(context)
    var cubeMode by remember(maliProfile) { mutableStateOf(CubeMode.defaultFor(maliProfile)) }
    var aioX64 by remember { mutableStateOf(true) }
    var gamePath by remember { mutableStateOf("") }
    var gameName by remember { mutableStateOf("") }
    var gameArgs by remember { mutableStateOf("") }
    var gameWarmup by remember { mutableStateOf("15") }
    var gameMeasure by remember { mutableStateOf("45") }
    var gameUntilEnd by remember { mutableStateOf(false) }
    var gamePreset by remember { mutableStateOf<BenchPreset?>(null) }
    var showPresets by remember { mutableStateOf(false) }
    var advanced by remember(container?.id, testMode, gamePath) { mutableStateOf(BenchChanges()) }
    val games = remember(container?.id, gameMode) {
        if (!gameMode) emptyList() else runCatching {
            ContainerManager(context).loadShortcuts().filter { it.container.id == container?.id }
        }.getOrDefault(emptyList())
    }
    LaunchedEffect(container?.id) { gamePath = ""; gameName = "" }
    LaunchedEffect(state.value, historyRevision) { conflicts = Bench.conflicts(context) }

    LaunchedEffect(container?.id) {
        val c = container ?: return@LaunchedEffect
        val installed = withContext(Dispatchers.IO) {
            runCatching {
                val cat = loadSettingsCatalog(context, arm64, allowNetwork = false)
                val translators = (if (arm64) cat.fex.installed.map { "FEXCore" to it } + cat.wow.installed.map { "Box64" to it }
                    else cat.box.installed.map { "Box64" to it }) +
                    if (Cross86Runtime.supported(c.getWineVersion().orEmpty())) {
                        Cross86Runtime.revisions(context).map { Cross86Runtime.EMULATOR to it }
                    } else emptyList()
                Choices(
                    cat.drivers.filter { it.installed },
                    cat.dxvk.installed.filter { it.isNotBlank() && !it.equals("None", true) },
                    translators,
                    cat.vkd3d.installed.filter { it.isNotBlank() && !it.equals("None", true) },
                )
            }.getOrElse { Choices(emptyList(), emptyList(), emptyList()) }
        }
        val driver = installed.drivers.firstOrNull { it.id.equals(drivers.firstOrNull(), true) }
        if (driver == null) drivers.clear() else drivers[0] = driver.id
        if (dxvks.first() !in installed.dxvk) dxvks[0] = "None"
        if (vkd3ds.first() !in installed.vkd3d) vkd3ds[0] = "None"
        emus.retainAll(installed.emulators)
        choices = installed
    }

    fun <T> toggleSelection(list: MutableList<T>, value: T, single: Boolean) {
        if (single) {
            if (value !in list) { list.clear(); list += value }
        } else if (value in list) list.remove(value) else list += value
    }
    fun <T> keepFirstSelection(list: MutableList<T>) {
        while (list.size > 1) list.removeAt(list.lastIndex)
    }
    fun selectTestMode(mode: String) {
        testMode = mode
        if (mode == "bannerlator" || mode == Combo.VULKAN) {
            keepFirstSelection(drivers); keepFirstSelection(wrappers); keepFirstSelection(dxvks)
            keepFirstSelection(vkd3ds); keepFirstSelection(emus)
            freqs.clear()
        }
    }

    if (ydc.visible) YdcDialog(ydc) {
        ydc.visible = false
        selectTestMode(Combo.VULKAN)
        testOptionsOpen = true
    }
    val s = state.value
    // Landscape: the tabs' top bar (Library / Containers / Settings / Benchmark), like the other tabs.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val mainActivity = LocalContext.current as? com.winlator.cmod.MainActivity
    Column(Modifier.fillMaxSize()) {
    if (landscape) com.winlator.cmod.ui.LandscapeMainNavigation(mainActivity, com.winlator.cmod.R.id.main_menu_bench, uiStr(R.string.l_nav_benchmark))
    LazyColumn(
        Modifier.fillMaxWidth().weight(1f).imePadding(),
        // Portrait: no top bar (as on Stores), this title stands in its place.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (landscape) 16.dp else 22.dp, bottom = 16.dp + bottomNavigationContentInset()), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            if (!landscape) Text(uiStr(R.string.l_nav_benchmark), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(uiStr(R.string.l_bench_runs_yurnbench_cpu_gpu_and_cpu), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }


        item {
            val testSummary = when {
                gameMode -> gameName.ifBlank { uiStr(R.string.l_bench_a_game) }
                vkMode -> "YDC · ${workload.title}"
                aioMode -> "Bannerlator · куб"
                else -> "YurNBench"
            }
            CollapsibleSection(uiStr(R.string.l_bench_what_to_run), testSummary, testOptionsOpen,
                onToggle = { testOptionsOpen = !testOptionsOpen }) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemedChoiceChip(selected = testMode == "yurnbench", onClick = { selectTestMode("yurnbench") }, label = { Text("YurNBench") })
                    ThemedChoiceChip(selected = gameMode, onClick = { selectTestMode("game") }, label = { Text(uiStr(R.string.l_bench_a_game)) })
                    ThemedChoiceChip(selected = aioMode, onClick = { selectTestMode("bannerlator") }, label = { Text("Bannerlator · куб") })
                    ThemedChoiceChip(selected = vkMode, onClick = { selectTestMode(Combo.VULKAN) }, label = { Text(YdcVulkan.TITLE) })
                    ThemedChoiceChip(selected = ydc.visible, onClick = ydc::open, label = { Text(uiStr(R.string.ydc_title)) })
                }
                if (gameMode) {
                    if (games.isEmpty()) Text(uiStr(R.string.l_bench_no_games_in_this_container), style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        games.forEach { g ->
                            ThemedChoiceChip(selected = gamePath == g.file.path, onClick = {
                                gamePath = g.file.path; gameName = g.name
                                // The game's own benchmark, found by its .exe (or its name).
                                val p = BenchGame.presetFor(g.path.orEmpty().replace('/', '\\').substringAfterLast('\\').trim('"'), g.name)
                                gamePreset = p
                                gameArgs = p?.args.orEmpty()
                                gameUntilEnd = p?.untilEnd ?: false
                            }, label = { Text(g.name) })
                        }
                    }
                    if (gamePath.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(gamePreset?.let { uiStr(R.string.l_bench_built_in_benchmark_1_s, it.title) } ?: uiStr(R.string.l_bench_no_known_benchmark_your_arguments_or),
                                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { showPresets = !showPresets }) { Text(if (showPresets) uiStr(R.string.l_bench_hide) else uiStr(R.string.l_bench_presets)) }
                        }
                        if (showPresets) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BenchPreset.ALL.forEach { p ->
                                ThemedChoiceChip(selected = gamePreset == p, onClick = {
                                    gamePreset = p; gameArgs = p.args; gameUntilEnd = p.untilEnd; showPresets = false
                                }, label = { Text(p.title) })
                            }
                            ThemedChoiceChip(selected = gamePreset == null, onClick = { gamePreset = null; gameArgs = ""; showPresets = false },
                                label = { Text(uiStr(R.string.l_qm_custom)) })
                        }
                        gamePreset?.note?.takeIf { it.isNotEmpty() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE3B341))
                        }
                        androidx.compose.material3.OutlinedTextField(value = gameArgs, onValueChange = { gameArgs = it },
                            label = { Text(uiStr(R.string.l_bench_benchmark_arguments_after_the_game_s)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(uiStr(R.string.l_bench_measure_until_the_game_ends_its), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall)
                            Switch(checked = gameUntilEnd, onCheckedChange = { gameUntilEnd = it })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.OutlinedTextField(value = gameWarmup, onValueChange = { gameWarmup = it.filter(Char::isDigit).take(3) },
                                label = { Text(uiStr(R.string.l_bench_warm_up_s)) }, singleLine = true, modifier = Modifier.weight(1f))
                            if (!gameUntilEnd) androidx.compose.material3.OutlinedTextField(value = gameMeasure, onValueChange = { gameMeasure = it.filter(Char::isDigit).take(3) },
                                label = { Text(uiStr(R.string.l_bench_measure_s)) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                    Text(uiStr(R.string.l_bench_the_fps_and_1_0_1),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (vkMode) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YdcWorkload.values().forEach { option ->
                            ThemedChoiceChip(selected = workload == option, onClick = { workload = option },
                                enabled = s?.running != true, label = { Text(option.title) })
                        }
                    }
                    if (workload.pressure || workload == YdcWorkload.TEXTURE) {
                        val pressure = workload.pressure
                        val graphicsPressure = workload == YdcWorkload.GRAPHICS_PRESSURE
                        val limit = if (graphicsPressure) graphicsLimit else pressureLimit
                        val choices = if (pressure) YdcWorkload.limits else (0..7).toList()
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            choices.forEach { value ->
                                ThemedChoiceChip(
                                    selected = value == (if (pressure) limit else bcFormat),
                                    enabled = s?.running != true,
                                    onClick = {
                                        if (graphicsPressure) graphicsLimit = value
                                        else if (pressure) pressureLimit = value
                                        else bcFormat = value
                                    },
                                    label = { Text(if (value == 0) "BC1–BC7" else workload.suffix(value).trim()) })
                            }
                        }
                    }
                    Text(uiStr(when (workload) {
                        YdcWorkload.COMPUTE -> R.string.ydc_vk_info
                        YdcWorkload.PRESSURE -> R.string.ydc_pressure
                        YdcWorkload.CHURN -> R.string.ydc_churn
                        YdcWorkload.TEXTURE -> R.string.ydc_texture
                        YdcWorkload.DESCRIPTORS -> R.string.ydc_descriptors
                        YdcWorkload.GRAPHICS -> R.string.ydc_graphics
                        YdcWorkload.TEXTURE_MEMORY -> R.string.ydc_texture_memory
                        YdcWorkload.GRAPHICS_PRESSURE -> R.string.ydc_graphics_pressure
                        YdcWorkload.STREAMING -> R.string.ydc_streaming
                        YdcWorkload.MIXED -> R.string.ydc_mixed
                    }), style = MaterialTheme.typography.bodySmall)
                    Text(uiStr(R.string.ydc_checkpoint), style = MaterialTheme.typography.bodySmall)
                    if (ydc.downloading) DownloadControls()
                    else OutlinedButton(enabled = !ydc.busy && s?.running != true,
                        onClick = { ydc.changeVulkan(!ydc.vulkanReady) }) {
                        Text(uiStr(if (ydc.vulkanReady) R.string.ydc_remove else R.string.ydc_vk_download))
                    }
                    if (ydc.vulkanError.isNotEmpty()) Text(ydc.vulkanError, color = MaterialTheme.colorScheme.error)
                } else if (aioMode) {
                    Text(uiStr(R.string.l_bench_aio_details), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemedChoiceChip(selected = aioX64, onClick = { aioX64 = true }, label = { Text("x64") })
                        ThemedChoiceChip(selected = !aioX64, onClick = { aioX64 = false }, label = { Text("x86") })
                    }
                    Text("GPU · " + com.winlator.cmod.core.GpuProfileManager.detect(context).renderer,
                        style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CubeMode.values().forEach { mode ->
                            ThemedChoiceChip(selected = cubeMode == mode, onClick = { cubeMode = mode },
                                label = { Text(mode.tag) })
                        }
                    }
                    Text(uiStr(when (cubeMode) {
                        CubeMode.CLASSIC -> R.string.bench_cube_classic
                        CubeMode.IMGUI -> R.string.bench_cube_imgui
                        else -> R.string.bench_cube_direct
                    }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            var rootOn by remember { mutableStateOf(RootMode.enabled(context)) }
            var checking by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            Section(uiStr(R.string.l_bench_precise_measurements_root)) {
                Text(uiStr(R.string.l_bench_with_root_real_cpu_cycles_and), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (rootOn) "On" else "Off", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Switch(checked = rootOn, onCheckedChange = { want ->
                        if (!want) { rootOn = false; RootMode.setEnabled(context, false); return@Switch }
                        checking = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { RootMode.available() }
                            checking = false
                            if (ok) { rootOn = true; RootMode.setEnabled(context, true); rootTick++ }
                            else Toast.makeText(context, uiStr(R.string.l_bench_no_root_access_or_it_was), Toast.LENGTH_LONG).show()
                        }
                    })
                }
                if (freqOptions.size <= 1 && rootState != com.winlator.cmod.perf.RootManager.RootState.UNAVAILABLE &&
                    rootState != com.winlator.cmod.perf.RootManager.RootState.GRANTED) {
                    TextButton(onClick = { scope.launch { com.winlator.cmod.perf.RootManager.requestGrant(); rootTick++ } }) {
                        Text(uiStr(R.string.l_qm_grant_root))
                    }
                }
            }
        }
        item {
            CollapsibleSection(uiStr(R.string.l_bench_container), container?.name.orEmpty(),
                containerOpen, onToggle = { containerOpen = !containerOpen }) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    containers.forEach { c ->
                        ThemedChoiceChip(selected = container?.id == c.id, onClick = { container = c; containerOpen = false },
                            label = { Text(c.name + " · " + c.getWineVersion().orEmpty().substringBefore("-arm64ec").take(24)) })
                    }
                }
            }
        }

        val ready = choices != null
        val ch = choices ?: defaults
        if (ch != null) {
            item {
                CollapsibleSection(uiStr(R.string.l_bench_gpu_drivers_1_s, drivers.size),
                    drivers.mapNotNull { id -> ch.drivers.firstOrNull { it.id == id }?.selectionLabel() }.joinToString(" · ").ifBlank { uiStr(R.string.l_bench_from_container) },
                    driversOpen, onToggle = { driversOpen = !driversOpen }) {
                    if (!ready) {
                        Text(uiStr(R.string.loading))
                        return@CollapsibleSection
                    }
                    if (ch.drivers.isEmpty()) Text(uiStr(R.string.l_bench_no_installed_drivers), style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ch.drivers.forEach { option ->
                            val (id, label) = option
                            ThemedChoiceChip(selected = id in drivers, onClick = {
                                if (id in drivers) toggleSelection(drivers, id, single)
                                else chooseDriver("$id $label", option.sourceId) { toggleSelection(drivers, id, single) }
                            }, label = { Text(label) })
                        }
                    }
                }
            }
            item {
                val installed = remember { com.winlator.cmod.contents.WrapperManager.installed(context) }
                val containerWrapper = container?.let {
                    Regex("(?:^|;)wrapper=([^;]*)").find(it.getGraphicsDriverConfig().orEmpty())?.groupValues?.get(1)
                }.orEmpty()
                CollapsibleSection(uiStr(R.string.l_bench_vulkan_wrappers_1_s, wrappers.size.coerceAtLeast(1)),
                    wrappers.mapNotNull { id -> installed.firstOrNull { it.id == id }?.selectionLabel() }.joinToString(" · ").ifBlank {
                        uiStr(R.string.l_bench_from_container) + (installed.firstOrNull { it.id == containerWrapper }?.let { " (${it.selectionLabel()})" } ?: "")
                    }, wrappersOpen, onToggle = { wrappersOpen = !wrappersOpen }) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemedChoiceChip(selected = wrappers.isEmpty(), onClick = { wrappers.clear() },
                            label = { Text(uiStr(R.string.l_bench_from_container) + (installed.firstOrNull { it.id == containerWrapper }?.let { " (${it.name})" } ?: "")) })
                        installed.forEach { w ->
                            ThemedChoiceChip(selected = w.id in wrappers, onClick = { toggleSelection(wrappers, w.id, single) },
                                label = { Text(w.name + (w.author?.let { " · $it" } ?: "")) })
                        }
                    }
                }
            }
            if (!vkMode) item {
                val none = uiStr(R.string.l_bench_none_use_container)
                CollapsibleSection("DXVK", dxvks.benchVersionSummary(none), layersOpen, onToggle = { layersOpen = !layersOpen },
                    secondRow = "VKD3D" to vkd3ds.benchVersionSummary(none)) {
                    if (!ready) {
                        Text(uiStr(R.string.loading))
                        return@CollapsibleSection
                    }
                    Text("DXVK", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemedChoiceChip(selected = dxvks.noBenchVersion(), onClick = { dxvks.selectBenchVersion("None", aioMode) },
                            label = { Text(uiStr(R.string.l_bench_none_use_container)) })
                        ch.dxvk.forEach { v -> ThemedChoiceChip(selected = v in dxvks,
                            onClick = { dxvks.selectBenchVersion(v, aioMode) }, label = { Text(v) }) }
                    }
                    if (ch.dxvk.isEmpty()) Text(uiStr(R.string.l_bench_no_installed_dxvk), style = MaterialTheme.typography.bodySmall)
                    Text("VKD3D", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemedChoiceChip(selected = vkd3ds.noBenchVersion(), onClick = { vkd3ds.selectBenchVersion("None", aioMode) },
                            label = { Text(uiStr(R.string.l_bench_none_use_container)) })
                        ch.vkd3d.forEach { v -> ThemedChoiceChip(selected = v in vkd3ds,
                            onClick = { vkd3ds.selectBenchVersion(v, aioMode) }, label = { Text(v) }) }
                    }
                    if (ch.vkd3d.isEmpty()) Text(uiStr(R.string.l_bench_no_installed_vkd3d), style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                val translatorSummary = emus.joinToString(" · ") { (id, version) -> translatorLabelForUi(id, version) }.ifBlank { uiStr(R.string.l_bench_from_container) }
                CollapsibleSection(uiStr(R.string.l_cpu_translator), translatorSummary, emulatorsOpen,
                    onToggle = { emulatorsOpen = !emulatorsOpen }) {
                    if (!ready) {
                        Text(uiStr(R.string.loading))
                        return@CollapsibleSection
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ch.emulators.forEach { e ->
                            ThemedChoiceChip(selected = e in emus, onClick = { toggleSelection(emus, e, single) },
                                label = { Text(if (e.first == Cross86Runtime.EMULATOR) uiStr(R.string.l_cross86_experimental, e.second)
                                    else translatorLabelForUi(e.first, e.second)) })
                        }
                    }
                }
            }
            if (emus.isNotEmpty()) item {
                CollapsibleSection(uiStr(R.string.l_bench_translator_presets),
                    listOfNotNull(
                        crossName.takeIf { it.isNotBlank() }?.let { "Cross86: " + presetLabel(crossPreset, it) },
                        fexPresets[fexPreset]?.let { "FEX: " + presetLabel(fexPreset, it) },
                        boxPresets[boxPreset]?.let { "Box64: " + presetLabel(boxPreset, it) }
                    ).joinToString(" · ").ifBlank { uiStr(R.string.l_bench_from_container) },
                    presetsOpen, onToggle = { presetsOpen = !presetsOpen }) {
                    if (emus.any { it.first == Cross86Runtime.EMULATOR }) {
                        SettingPresetChoice(uiStr(R.string.l_cross86_preset), PresetKind.CROSS86,
                            crossPreset.ifBlank { container?.cross86Preset ?: Cross86Presets.DEFAULT },
                            "benchmark-cross86", crossRevision = emus.firstOrNull {
                                it.first == Cross86Runtime.EMULATOR && it.second == "c250de87"
                            }?.second) { crossPreset = it }
                        ThemedChoiceChip(selected = crossPreset.isBlank(), onClick = { crossPreset = "" },
                            label = { Text(uiStr(R.string.l_bench_container_preset)) })
                    }
                    if (emus.any { it.first == "FEXCore" }) {
                        SettingPresetChoice(uiStr(R.string.l_bench_fex_preset), PresetKind.FEXCORE,
                            fexPreset.ifBlank { container?.getFEXCorePreset().orEmpty().ifBlank { FEXCorePreset.INTERMEDIATE } },
                            "benchmark-fex", onSelected = { fexPreset = it }, hideAutoScopedCustom = true)
                        ThemedChoiceChip(selected = fexPreset.isBlank(), onClick = { fexPreset = "" },
                            label = { Text(uiStr(R.string.l_bench_container_preset)) })
                    }
                    if (emus.any { it.first == "Box64" }) {
                        val label = if (arm64) R.string.l_bench_wow_preset else R.string.l_bench_box_preset
                        SettingPresetChoice(uiStr(label), PresetKind.BOX64,
                            boxPreset.ifBlank { container?.getBox64Preset().orEmpty().ifBlank { com.winlator.cmod.box64.Box64Preset.COMPATIBILITY } },
                            "benchmark-box64", onSelected = { boxPreset = it }, hideAutoScopedCustom = true)
                        ThemedChoiceChip(selected = boxPreset.isBlank(), onClick = { boxPreset = "" },
                            label = { Text(uiStr(R.string.l_bench_container_preset)) })
                    }
                }
            }
            item(key = "advanced") {
                CollapsibleSection(uiStr(R.string.bench_more), uiStr(R.string.bench_more_count, advanced.count),
                    advancedOpen, onToggle = { advancedOpen = !advancedOpen }) {
                    container?.let { c ->
                        androidx.compose.runtime.key(c.id, testMode, gamePath) {
                            BenchAdvanced(c, games.firstOrNull { it.file.path == gamePath }, testMode == "yurnbench",
                                drivers.firstOrNull(), dxvks.firstOrNull(), vkd3ds.firstOrNull(), advanced.values) { advanced = it }
                        }
                    }
                }
            }
            item(key = "logs") {
                SessionLogSettings(logMode, customLogs, uiStr(R.string.l_log_benchmark),
                    onModeChanged = { logMode = it }, onCustomChanged = { customLogs = it })
            }
            item {
                val c0 = container
                val currentDxvk = readConfig(c0?.getDXWrapperConfig(), "version", ',')
                val currentVkd3d = readConfig(c0?.getDXWrapperConfig(), "vkd3dVersion", ',')
                val currentDxvkForRun = currentDxvk.ifBlank {
                    if (c0?.getDXWrapper()?.contains("dxvk", true) == true) com.winlator.cmod.core.DefaultVersion.DXVK else "None"
                }
                val currentVkd3dForRun = currentVkd3d.ifBlank { "None" }
                val synthetic = testMode == "yurnbench"
                val dxvkVersions = dxvks.benchVersions(synthetic, currentDxvkForRun)
                val vkd3dVersions = vkd3ds.benchVersions(synthetic, currentVkd3dForRun)
                // VKD3D still needs DXGI. This dependency must never enqueue a DX11 run.
                val dxgi = if (synthetic) benchDxgi(currentDxvkForRun, arm64) else currentDxvkForRun
                fun label(d: String) = ch.drivers.firstOrNull { it.id == d }?.label ?: d
                val wrapperNames = com.winlator.cmod.contents.WrapperManager.installed(context).associate { it.id to it.name }
                val ws = if (wrappers.isEmpty()) listOf("") else wrappers.toList()
                val defaultWrapper = if (vkMode) Regex("(?:^|;)wrapper=([^;]*)")
                    .find(c0?.getGraphicsDriverConfig().orEmpty())?.groupValues?.get(1).orEmpty() else ""
                val base = if (vkMode) {
                    drivers.flatMap { d -> emus.map { e ->
                        Combo(d, label(d), "", e.first, e.second, Combo.VULKAN, workload = workload,
                            vkOption = when (workload) {
                                YdcWorkload.PRESSURE -> pressureLimit
                                YdcWorkload.GRAPHICS_PRESSURE -> graphicsLimit
                                YdcWorkload.TEXTURE -> bcFormat
                                else -> 0
                            })
                    } }
                } else if (aioMode) {
                    val vkd3d = vkd3dVersions.firstOrNull() ?: currentVkd3dForRun
                    val dxvk = (dxvkVersions.firstOrNull() ?: currentDxvkForRun).let {
                        if (it.equals("None", true) && !vkd3d.equals("None", true)) com.winlator.cmod.core.DefaultVersion.DXVK else it
                    }
                    drivers.flatMap { d -> emus.map { e ->
                        Combo(d, label(d), dxvk, e.first, e.second, Combo.API11, vkd3d)
                    } }
                } else {
                    drivers.flatMap { d ->
                        dxvkVersions.filterNot { it.equals("None", true) }.map { x -> emus.map { e -> Combo(d, label(d), x, e.first, e.second) } }.flatten() +
                            vkd3dVersions.filterNot { it.equals("None", true) }.map { v ->
                                emus.map { e -> Combo(d, label(d), dxgi, e.first, e.second, Combo.API12, v) }
                            }.flatten()
                    }
                }
                val configured = base.map { combo ->
                    val fex = fexPreset.takeIf { arm64 && combo.emulator == "FEXCore" }.orEmpty()
                    val box = boxPreset.takeIf { combo.emulator == "Box64" }.orEmpty()
                    val cross = if (combo.emulator == Cross86Runtime.EMULATOR)
                        crossPreset.ifBlank { container?.cross86Preset ?: Cross86Presets.DEFAULT } else ""
                    val presetLabel = listOfNotNull(
                        cross.takeIf { it.isNotEmpty() }?.let { "Cross86 ${Cross86Presets.builtins[it] ?: it}" },
                        fexPresets[fex]?.let { "FEX $it" },
                        boxPresets[box]?.let { (if (arm64) "WOWBox64 " else "Box64 ") + it },
                    ).joinToString(" · ")
                    combo.copy(
                        advanced = advanced.values,
                        sceneRepeats = if (testMode != "yurnbench") 0 else 1,
                        sceneVersion = if (testMode != "yurnbench") 0 else Combo.SCENE_VERSION,
                        fexPreset = fex, boxPreset = box, crossPreset = cross, presetLabel = presetLabel,
                    )
                }
                val withWrappers = ws.flatMap { w ->
                    val effective = w.ifEmpty { defaultWrapper }
                    configured.map { it.copy(wrapper = w, wrapperLabel = wrapperNames[effective] ?: effective) }
                }
                val combos = if (freqs.isEmpty() || single) withWrappers
                    else withWrappers.flatMap { combo -> freqOptions.filter { it.first in freqs }.map { (code, name) ->
                        combo.copy(freq = code, freqLabel = name)
                    } }
                val proton = container?.getWineVersion().orEmpty()
                val known = if (testMode == "yurnbench") combos.count { Bench.conflictFor(conflicts, proton, it) != null } else 0
                val game = if (gameMode && gamePath.isNotEmpty()) BenchGame(gamePath, gameName, gameArgs.trim(),
                        gameWarmup.toIntOrNull()?.coerceIn(0, 600) ?: 15,
                        if (gameUntilEnd) BenchGame.UNTIL_END else gameMeasure.toIntOrNull()?.coerceIn(10, 600) ?: 45) else null
                // A game: loading (~1.5 min) + warm-up + measurement per run. Bannerlator is launched as a live app.
                val perRun = if (game != null) 90 + game.warmup + (if (game.measure == BenchGame.UNTIL_END) 120 else game.measure) else 80
                val minutes = ((combos.size - known) * perRun + 60 + 59) / 60
                val canLaunch = ready && (!single || combos.size == 1) && (!vkMode || (ydc.vulkanReady && !ydc.busy))
                if (vkMode) Text(if (combos.size == 1) combos.first().label else uiStr(R.string.ydc_choose),
                    style = MaterialTheme.typography.bodySmall)
                else if (aioMode) Text(uiStr(R.string.l_bench_aio_one_bundle),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (synthetic && dxvkVersions.isEmpty() && vkd3dVersions.isEmpty())
                    Text(uiStr(R.string.l_bench_choose_api), style = MaterialTheme.typography.bodyMedium)
                else Text(uiStr(R.string.l_bench_bundles_1_s, combos.size) + (if (known > 0) uiStr(R.string.l_bench_known_skipped, known) else "") +
                        uiStr(R.string.l_bench_about_min, minutes) + if (combos.size - known > 24) uiStr(R.string.l_bench_large_series) else "",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(enabled = combos.isNotEmpty() && canLaunch && s?.running != true && container != null &&
                    (testMode == "yurnbench" || single || game != null), onClick = {
                    val selectedContainer = container ?: return@Button
                    if (aioMode) {
                        val activity = context.findActivity()
                        val combo = combos.singleOrNull()
                        if (activity == null || combo == null) {
                            Toast.makeText(context, uiStr(R.string.l_bench_aio_one_bundle_required), Toast.LENGTH_LONG).show()
                        } else runCatching { Bench.launchBannerlatorCube(activity, selectedContainer, combo, aioX64, cubeMode, runLogs()) }
                            .onFailure {
                                android.util.Log.w("AioGraphicsTest", "Could not open the live cube", it)
                                Toast.makeText(context, uiStr(R.string.l_bench_aio_launch_failed), Toast.LENGTH_LONG).show()
                            }
                    } else start(selectedContainer.id, combos, false, "", game, runLogs())
                }) { Text(if (aioMode) uiStr(R.string.l_bench_open_cube) else uiStr(R.string.l_bench_start)) }
            }
        }
        if (s != null && (s.running || s.results.isNotEmpty())) {
            item { Progress(s, cooling.value, stop, reset) }
            s.results.lastOrNull()?.takeIf { it.combo.vulkan }?.let { run ->
                item {
                    Section("YDC Vulkan · ${run.status}") {
                        Text(run.combo.label, style = MaterialTheme.typography.bodySmall)
                        Text(run.detail)
                        Text(uiStr(R.string.ydc_battery, run.tempBefore, run.tempAfter))
                    }
                }
            }
            if (!s.running && !s.long && s.next == s.combos.size && Bench.confirmation(s).isNotEmpty()) item {
                Section(uiStr(R.string.l_bench_confirm_the_best)) {
                    Text(uiStr(if (s.game != null) R.string.l_bench_runs_every_working_bundle_3_times else R.string.l_bench_confirm_api, Bench.confirmation(s).size * (if (s.game != null) 4 else 5) / 2),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { start(s.containerId, Bench.confirmation(s), true, s.wrapper, s.game, runLogs()) }) { Text(uiStr(R.string.l_bench_confirm_best_long_runs)) }
                }
            }
            listOf(Combo.API11 to "DX11 (DXVK)", Combo.API12 to "DX12 (VKD3D)").forEach { (api, title) ->
                val runs = s.results.filter { it.combo.api == api }
                if (runs.isEmpty()) return@forEach
                val groups = Bench.aggregate(runs).sortedBy { it.combo.sceneRepeats }
                val bestByRepeat = groups.filter { it.ok.isNotEmpty() }
                    .groupBy { it.combo.sceneVersion to it.combo.sceneRepeats }.mapValues { (_, bundles) -> bundles.first() }
                item { Text(title + if (s.long) uiStr(R.string.l_bench_confirmation_1_s_runs_each, groups.firstOrNull()?.runs?.size ?: 0) else "",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                items(groups.size) { i ->
                    val g = groups[i]
                    val shown = g.ok.maxByOrNull { it.score } ?: g.runs.last()
                    val bestGroup = bestByRepeat[g.combo.sceneVersion to g.combo.sceneRepeats]
                    val tie = bestGroup != null && g.ok.isNotEmpty() && Bench.tie(g, bestGroup)
                    ResultCard(shown, g.combo.key == bestGroup?.combo?.key, if (g.runs.size > 1) g else null, tie,
                        s.game != null, s.game?.canApplyToGame != false) {
                        val game = s.game
                        if (game != null) {
                            if (Bench.applyToGame(game, g.combo)) Toast.makeText(context, uiStr(R.string.l_bench_applied_to_1_s, game.name), Toast.LENGTH_SHORT).show()
                        } else if (Bench.apply(context, s.containerId, g.combo)) Toast.makeText(context, uiStr(R.string.l_bench_applied_to_the_container), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)); Text(uiStr(R.string.l_bench_new_series), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        }


        item { HistorySection() }
        item { TestLogSection(historyRevision) }
        val proton = container?.getWineVersion().orEmpty()
        val mine = conflicts.filter { it.proton == proton || it.gpuDeviceError }
        if (mine.isNotEmpty()) item {
            CollapsibleSection(uiStr(if (mine.any { it.gpuDeviceError }) R.string.l_gpu_device_error_conflicts
                else R.string.l_bench_known_conflicts_with_this_proton_1, mine.size),
                "${mine.size}", conflictsOpen, onToggle = { conflictsOpen = !conflictsOpen }) {
                mine.asReversed().forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (c.gpuDeviceError) {
                                Text(uiStr(R.string.l_gpu_device_error_title), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error)
                            }
                            Text(if (c.gpuDeviceError) listOf(c.label, c.proton).filter(String::isNotBlank).joinToString(" · ")
                                else c.label, style = MaterialTheme.typography.bodyMedium)
                            Text(c.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (c.gpuDeviceError) Int.MAX_VALUE else 2)
                        }
                        TextButton(onClick = { Bench.forgetConflict(context, c); conflicts = Bench.conflicts(context) }) { Text(uiStr(if (c.gpuDeviceError) R.string.l_gpu_device_error_forget else R.string.l_bench_retry)) }
                    }
                }
                TextButton(onClick = { Bench.forgetConflicts(context); conflicts = emptyList() }) { Text(uiStr(R.string.l_bench_forget_all_conflicts)) }
            }
        }
    }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier = modifier.appearanceSurfaceEffect(MaterialTheme.shapes.medium), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun CollapsibleSection(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondRow: Pair<String, String>? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.alpha(if (enabled) 1f else 0.42f).appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = scheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, scheme.outlineVariant))
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 11.dp)) {
                SettingSelection(title, summary, forceBadge = true)
                secondRow?.let { (label, value) -> SettingSelection(label, value, forceBadge = true) }
            }
            AnimatedVisibility(
                visible = expanded && enabled,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
            }
        }
    }
}

@Composable
private fun Progress(s: BenchState, cooling: String?, stop: () -> Unit, reset: () -> Unit) {
    Section((if (s.long) uiStr(R.string.l_bench_confirmation_prefix) else "") +
        if (s.running) uiStr(R.string.l_bench_running_1_s_of_2_s, minOf(s.next + 1, s.combos.size), s.combos.size) else uiStr(R.string.l_bench_series_done, s.results.size, s.combos.size)) {
        cooling?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF58A6FF)) }
        LinearProgressIndicator(progress = { if (s.combos.isEmpty()) 0f else s.results.size.toFloat() / s.combos.size }, modifier = Modifier.fillMaxWidth())
        if (!s.running) {
            when (s.results.lastOrNull()?.status) {
                GpuDeviceError.STATUS ->
                    Text(uiStr(R.string.l_gpu_device_error_bench), color = MaterialTheme.colorScheme.error)
                Bench.INTERRUPTED ->
                    Text(uiStr(R.string.l_bench_run_interrupted), color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
        if (s.running) s.combos.getOrNull(s.next)?.let { Text(uiStr(R.string.l_bench_next_1_s, it.label), style = MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.running) OutlinedButton(onClick = stop) { Text(uiStr(R.string.l_bench_stop)) }
            TextButton(onClick = reset) { Text(uiStr(R.string.l_bench_clear_results)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoadStages(runKey: String, data: org.json.JSONObject) {
    var open by remember(runKey) { mutableStateOf(false) }
    var phase by remember(runKey) { mutableStateOf("gpu") }
    val phases = listOf("gpu" to "GPU", "cpu" to "CPU", "mix" to "CPU + GPU")
        .filter { (id, _) -> data.optJSONArray(id)?.length()?.let { it > 0 } == true }
    if (phases.isEmpty()) return
    TextButton(onClick = { open = !open }) {
        Text(uiStr(if (open) R.string.l_bench_hide_load_stages else R.string.l_bench_load_stages))
    }
    if (!open) return
    val current = phase.takeIf { id -> phases.any { it.first == id } } ?: phases.first().first
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        phases.forEach { (id, label) ->
            ThemedChoiceChip(selected = id == current, onClick = { phase = id }, label = { Text(label) })
        }
    }
    val rows = data.optJSONArray(current) ?: return
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        val metrics = listOfNotNull(
            row.optDouble("fps").takeIf { it.isFinite() }?.let { "${f(it)} FPS" },
            row.optDouble("gpu_ms").takeIf { it.isFinite() }?.let { "GPU ${String.format("%.2f", it)} ms" },
            row.optDouble("cpu_mops").takeIf { it.isFinite() }?.let { "CPU ${f(it)} Mops" },
        )
        Text("${row.optInt("level")}%   ${metrics.joinToString(" · ").ifEmpty { "—" }}",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ResultCard(r: RunResult, best: Boolean, agg: Bench.Aggregate?, tie: Boolean = false, game: Boolean = false,
                       applyAllowed: Boolean = true, apply: () -> Unit) {
    Surface(modifier = Modifier.appearanceSurfaceEffect(MaterialTheme.shapes.medium), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface, border = appearanceBorder(MaterialTheme.colorScheme.selectionTileBorder(best))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.combo.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(16.dp))
                Text(if (agg != null && agg.ok.isNotEmpty()) "${agg.score}" else if (r.ok) "${r.score}" else r.status, fontWeight = FontWeight.Bold,
                    color = when { r.ok -> MaterialTheme.colorScheme.primary; r.status == "skipped" -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.error })
            }
            if (tie) Text(uiStr(R.string.l_bench_as_good_as_the_best_within), style = MaterialTheme.typography.bodySmall, color = Color(0xFF3FB950))
            if (r.device.isNotBlank()) Text(listOf(r.device, r.resolution.replace('x', '×')).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (agg != null) Text(uiStr(R.string.l_bench_average_of_1_s_of_2, agg.ok.size, agg.runs.size, agg.min, agg.max, agg.spreadPercent) +
                (if (agg.ok.size < agg.runs.size) uiStr(R.string.l_bench_failed_n, agg.runs.size - agg.ok.size) else "") + uiStr(R.string.l_bench_details_best),
                style = MaterialTheme.typography.bodySmall, color = Color(0xFF58A6FF))
            if (r.ok && game) {
                GameTiming(r)
                Text(uiStr(R.string.l_bench_game_1_s_fps_1_low, f(r.mix.avg), f(r.mix.low1)) +
                    (r.telemetry.optDouble("game_low01", 0.0).takeIf { it > 0 }?.let { uiStr(R.string.l_bench_0_1_low_1_s, f(it)) } ?: "") + ")",
                    style = MaterialTheme.typography.bodySmall)
                if (r.detail.isNotBlank()) Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(clocks(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(uiStr(R.string.l_bench_battery_1_s_2_s_c, f(r.tempBefore.toDouble()), f(r.tempAfter.toDouble())) +
                    (if (r.maxCpuTemp > 0) uiStr(R.string.l_bench_cpu_up_to_1_s_c, r.maxCpuTemp) else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (r.ok) {
                Text("GPU ${f(r.gpu.avg)} FPS (1% low ${f(r.gpu.low1)}) · CPU+GPU ${f(r.mix.avg)} FPS (1% low ${f(r.mix.low1)})",
                    style = MaterialTheme.typography.bodySmall)
                if (r.gpu.gpuMs > 0) Text("GPU work ${String.format("%.1f", r.gpu.gpuMs)} ms per scene → ${r.gpu.gpuFps.toInt()} FPS" +
                    (if (r.gpu.gpuLow1 > 0) " (1% low ${r.gpu.gpuLow1.toInt()})" else "") +
                    (if (r.gpuReps > 1) " at full GPU load (${r.gpuReps} scenes per frame)" else " if only the GPU limited") +
                    (if (r.mix.gpuMs > 0) " · CPU+GPU phase ${String.format("%.1f", r.mix.gpuMs)} ms" else ""),
                    style = MaterialTheme.typography.bodySmall)
                Text("CPU ${r.cpuSt.toInt()} / ${r.cpuMt.toInt()} Mops (1 core / all)" +
                    (if (r.cpuPerMcycle > 0) " · ${String.format("%.2f", r.cpuPerMcycle)} ops per CPU cycle" +
                        when (r.cyclesSource) { "hw" -> uiStr(R.string.l_bench_hardware_counters); "busy" -> uiStr(R.string.l_bench_game_s_cpu_time); else -> uiStr(R.string.l_bench_from_clocks) } else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                cpuUse(r)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(clocks(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.throttlePercent >= 3) Text(uiStr(R.string.l_bench_throttled_1_s_at_full_clocks, r.scoreFullClocks, r.throttlePercent),
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFE3B341))
                Text(uiStr(R.string.l_bench_battery_1_s_2_s_c, f(r.tempBefore.toDouble()), f(r.tempAfter.toDouble())) +
                    (if (r.maxCpuTemp > 0) uiStr(R.string.l_bench_cpu_up_to_1_s_c, r.maxCpuTemp) else "") + (if (r.adapter.isNotBlank()) " · ${r.adapter}" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (r.detail.isNotBlank()) Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!game) r.telemetry.optJSONObject("stages")?.let { LoadStages(r.combo.key, it) }
            if (best && applyAllowed) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.l_bench_best), color = Color(0xFF3FB950), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = apply) { Text(if (game) uiStr(R.string.l_bench_apply_to_the_game) else uiStr(R.string.l_bench_apply_to_container)) }
            }
        }
    }
}

private fun f(v: Double) = if (v >= 100) v.toInt().toString() else String.format("%.1f", v)

/** "GPU 640 MHz (71% of max), busy 96% · CPU 2.4 GHz (88%)": clocks per phase from the telemetry. */
private fun clocks(r: RunResult): String {
    val parts = ArrayList<String>()
    // A game run has one phase ("mix": CPU and GPU together); YurNBench has separate GPU / CPU phases.
    val game = r.phase == "game"
    val gp = if (game) "mix" else "gpu"
    val cp = if (game) "mix" else "cpu"
    val g = r.gpuMhz(gp)
    val gRatio = if (game) r.mixGpuRatio else r.gpuRatio
    if (g > 0) parts += "GPU ${g.toInt()} MHz" + (gRatio?.let { " (${(it * 100).toInt()}%)" } ?: "") +
        r.gpuBusy(gp).takeIf { it >= 0 }?.let { ", busy ${it.toInt()}%" }.orEmpty()
    else r.gpuBusy(gp).takeIf { it >= 0 }?.let { parts += "GPU busy ${it.toInt()}%" }
    val c = r.cpuMhz(cp)
    val cRatio = if (game) r.mixCpuRatio else r.cpuMtRatio
    val hw = r.hwMhz(cp)
    if (hw > 0) parts += uiStr(R.string.l_bench_cpu_by_cycles, String.format("%.2f", hw / 1000),
        if (c > 0) String.format("%.2f", c / 1000) else "—")
    else if (c > 0) parts += "CPU ${String.format("%.2f", c / 1000)} GHz" + (cRatio?.let { " (${(it * 100).toInt()}%)" } ?: "")
    return if (parts.isEmpty()) uiStr(R.string.l_bench_clocks_not_readable_on_this_phone) else parts.joinToString(" · ")
}

/** "Game CPU: 87% of all cores, 21.4 s CPU time · IPC 1.42" from the CPU and CPU+GPU phases. */
private fun cpuUse(r: RunResult): String? {
    val parts = ArrayList<String>()
    val load = r.cpuLoad("cpu")
    if (load >= 0) parts += "Game CPU load ${(load * 100).toInt()}% of all cores (CPU phase), ${String.format("%.1f", r.procCpu("cpu") + r.procCpu("gpu") + r.procCpu("mix"))} s CPU time"
    val mixLoad = r.cpuLoad("mix")
    if (mixLoad >= 0) parts += "${(mixLoad * 100).toInt()}% in CPU+GPU"
    if (r.ipc("cpu") > 0) parts += "IPC ${String.format("%.2f", r.ipc("cpu"))}"
    if (r.rootUsed && r.rootNote.isNotBlank()) parts += "root: ${r.rootNote}"
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun HistorySection() {
    val context = LocalContext.current
    var history by remember { mutableStateOf(Bench.history(context)) }
    var open by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val added = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { Bench.importHistory(context, it.readText()) } ?: 0
            }.getOrDefault(0)
            history = Bench.history(context)
            if (added > 0) open = true
            Toast.makeText(context, uiStr(R.string.l_bench_imported_results_1_s, added), Toast.LENGTH_SHORT).show()
        }
    }
    Section(uiStr(R.string.l_bench_history_of_best_bundles_1_s, history.size)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }) {
                Text(uiStr(R.string.l_bench_import_comparison))
            }
            if (history.isNotEmpty()) TextButton(onClick = { open = !open }) {
                Text(if (open) uiStr(R.string.l_bench_hide) else uiStr(R.string.l_bench_show))
            }
        }
        if (open && history.isNotEmpty()) {
            val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            history.forEach { h ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((if (h.api == Combo.API12) "DX12 · " else "DX11 · ") + h.label, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(16.dp))
                        Text("${h.score}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(listOf(fmt.format(java.util.Date(h.date * 1000)),
                        if (h.long) uiStr(R.string.l_bench_confirmed_1_s_runs_2_s, h.runs, h.spread) else uiStr(R.string.l_bench_best_of_1_s, h.bundles),
                        "GPU ${h.gpuFps.toInt()} · CPU+GPU ${f(h.mixFps)} FPS",
                        listOf(h.device, h.resolution.replace('x', '×')).filter { it.isNotBlank() }.joinToString(" · "),
                        h.container + " · " + h.proton)
                        .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { Bench.clearHistory(context); history = emptyList() }) { Text(uiStr(R.string.l_bench_clear_history)) }
        }
    }
}

/** Every run of every series, filterable by its settings: pick drivers (or wrappers, DXVK, ...) and see their results. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestLogSection(historyRevision: Int) {
    val context = LocalContext.current
    var log by remember(historyRevision) { mutableStateOf(Bench.runLog(context)) }
    var open by remember { mutableStateOf(false) }
    var failed by remember(historyRevision) {
        mutableStateOf(log.lastOrNull()?.run?.status == GpuDeviceError.STATUS)
    }
    if (log.isEmpty()) return
    val filters = remember { mutableStateMapOf<String, Set<String>>() }
    fun apiLabel(run: RunResult) = run.telemetry.optString("cubeMode").ifEmpty { if (run.combo.vulkan) "Vulkan" else if (run.combo.dx12) "DX12" else "DX11" }
    val dims: List<Pair<String, (Bench.LoggedRun) -> String>> = listOf(
        uiStr(R.string.bench_game_label) to { e -> e.run.telemetry.optString("gameName").ifBlank { if (e.run.combo.vulkan) YdcVulkan.TITLE else if (e.run.telemetry.optBoolean("game")) "—" else "YurNBench" } },
        "API" to { e -> apiLabel(e.run) },
        uiStr(R.string.l_bench_driver) to { e -> e.run.combo.driverLabel },
        uiStr(R.string.l_bench_wrapper) to { e -> e.run.combo.wrapperLabel.ifEmpty { uiStr(R.string.l_bench_container_s) } },
        "DXVK / VKD3D" to { e -> e.run.combo.layer },
        "FEX / Cross86 / Box64" to { e -> translatorLabelForUi(e.run.combo.emulator, e.run.combo.emulatorVersion) },
        "Proton" to { e -> e.proton.ifEmpty { "?" } },
        uiStr(R.string.l_bench_container) to { e -> e.container.ifEmpty { "?" } },
    )
    Section(uiStr(R.string.l_bench_test_history_1_s_runs, log.size)) {
        TextButton(onClick = { open = !open }) { Text(if (open) uiStr(R.string.l_bench_hide) else uiStr(R.string.l_bench_show)) }
        if (open) {
            dims.forEach { (name, key) ->
                val values = log.map(key).distinct().sorted()
                if (values.size < 2) return@forEach
                val sel = filters[name].orEmpty()
                Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    values.forEach { v ->
                        ThemedChoiceChip(selected = v in sel, onClick = { filters[name] = if (v in sel) sel - v else sel + v },
                            label = { Text(v, style = MaterialTheme.typography.bodySmall) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThemedChoiceChip(selected = failed, onClick = { failed = !failed }, label = { Text(uiStr(R.string.l_bench_show_failed)) })
                Spacer(Modifier.width(8.dp))
                if (filters.values.any { it.isNotEmpty() }) TextButton(onClick = { filters.clear() }) { Text(uiStr(R.string.l_bench_reset_filters)) }
            }
            val shown = log.filter { e ->
                (failed || e.run.ok) && dims.all { (name, key) -> filters[name].orEmpty().let { it.isEmpty() || key(e) in it } }
            }
            // Bundles averaged over their runs, best first; each line shows how many runs and the spread.
            fun key(e: Bench.LoggedRun) = listOf(e.run.combo.key, e.proton, e.device, e.run.resolution,
                e.run.telemetry.optBoolean("game").toString(), e.run.telemetry.optString("gameName"))
            val allRuns = log.groupBy(::key)
            if (shown.any { it.run.telemetry.has("gameName") })
                Text(uiStr(R.string.bench_rule), style = MaterialTheme.typography.bodySmall)
            val groups = shown.groupBy(::key).values.map { runs ->
                val ok = runs.filter { it.run.ok }.map { it.run.score }
                Triple(runs, if (ok.isEmpty()) -1 else ok.average().toInt(), ok)
            }.sortedByDescending { it.second }.sortedByDescending { (runs) ->
                // Keep recent GPU failures visible even when 100 scored bundles already exist.
                runs.last().takeIf { it.run.status == GpuDeviceError.STATUS }?.date ?: 0L
            }
            val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            Text(uiStr(R.string.l_bench_1_s_bundles_2_s_runs, groups.size, shown.size), style = MaterialTheme.typography.bodySmall)
            groups.take(100).forEach { (runs, avg, ok) ->
                val last = runs.last()
                Column(Modifier.padding(vertical = 4.dp)) {
                    val title = last.run.telemetry.optString("gameName")
                    if (title.isNotBlank()) {
                        Text(title, fontWeight = FontWeight.Bold)
                        Compatibility(allRuns.getValue(key(last)))
                        if (last.run.ok) GameTiming(last.run)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(apiLabel(last.run) + " · " + last.run.combo.label, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(16.dp))
                        Text(if (avg >= 0 && !last.run.combo.vulkan) "$avg" else last.run.status, fontWeight = FontWeight.Bold,
                            color = if (avg >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                    if (last.run.status == GpuDeviceError.STATUS) {
                        Text(uiStr(R.string.l_gpu_device_error_title) + " · " + last.run.detail,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    val spread = if (ok.size > 1) " (${ok.min()}–${ok.max()})" else ""
                    Text(listOf(uiStr(R.string.l_bench_runs_1_s, runs.size) + spread,
                        uiStr(R.string.l_bench_last) + fmt.format(java.util.Date(last.date * 1000)),
                        listOf(last.device, last.run.resolution.replace('x', '×'), last.container, last.proton)
                            .filter { it.isNotBlank() }.joinToString(" · "))
                        .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { Bench.clearRunLog(context); log = emptyList() }) { Text(uiStr(R.string.l_bench_clear_test_history)) }
        }
    }
}

@Composable
private fun GameTiming(run: RunResult) {
    val t = run.telemetry.optJSONObject("timing") ?: return
    if (t.optInt("samples") < 100) {
        Text(uiStr(R.string.bench_no_timing), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(uiStr(R.string.bench_timing, t.optInt("p95"), t.optInt("p99"), f(t.optDouble("worst"))),
        style = MaterialTheme.typography.bodySmall)
    Text(uiStr(R.string.bench_stalls, t.optInt("over50"), t.optInt("over100"), t.optInt("over250")),
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Compatibility(history: List<Bench.LoggedRun>) {
    val attempts = history.map { it.run }.filter { it.status !in listOf("skipped", "interrupted") }
    val complete = attempts.filter { it.ok && !it.telemetry.optBoolean("partial") }
    val measured = complete.filter { it.telemetry.optDouble("measured", 0.0) >= 10 && it.mix.avg > 0 && it.mix.low1 > 0 }
    val estimate = when {
        attempts.size < 2 -> R.string.bench_unknown
        complete.size < attempts.size -> R.string.bench_unstable
        measured.size < 2 -> R.string.bench_unknown
        measured.all { it.mix.avg >= 30 && it.mix.low1 >= 20 } -> R.string.bench_smooth
        else -> R.string.bench_slow
    }
    Text(uiStr(R.string.bench_local, uiStr(estimate), complete.size, attempts.size), style = MaterialTheme.typography.bodySmall)
    if (measured.isNotEmpty()) Text("AVG ${f(measured.map { it.mix.avg }.average())} FPS · 1% Low ${f(measured.map { it.mix.low1 }.average())} FPS",
        style = MaterialTheme.typography.bodySmall)
}
