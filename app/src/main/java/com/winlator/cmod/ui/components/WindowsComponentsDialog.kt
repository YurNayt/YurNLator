package com.winlator.cmod.ui.components

import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.ComponentDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.winlator.cmod.components.Component
import com.winlator.cmod.components.ComponentCatalog
import com.winlator.cmod.components.ComponentDownload
import com.winlator.cmod.components.ComponentExecInstaller
import com.winlator.cmod.components.ComponentInstallRecords
import com.winlator.cmod.components.ComponentInstaller
import com.winlator.cmod.components.ComponentPrograms
import com.winlator.cmod.components.ComponentUninstaller
import com.winlator.cmod.components.DependencyDetector
import com.winlator.cmod.components.GameImports
import com.winlator.cmod.components.OfflineComponentInstaller
import com.winlator.cmod.components.PrefixInstalledDetector
import com.winlator.cmod.container.Container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/**
 * Windows components to download into a container (Visual C++, .NET, DirectX parts, PhysX, XNA,
 * OpenAL…). Catalog and installers ported from Bannerlator (GPL-3.0): most components are laid
 * out straight into the prefix without running their setup, so the container stays closed.
 *
 * [recommendFor]: a game's exe; the dialog then opens on what that game needs (its imports and the
 * redistributables in its folder) and offers to install them together.
 */
object WindowsComponentsDialog {
    @JvmStatic
    @JvmOverloads
    fun show(context: Context, container: Container, paneBounds: Rect? = null) =
        open(context, container, null, emptyList(), paneBounds)

    /**
     * After a game is added: looks for the components it needs that the container lacks and, when
     * there are some, offers them. Does nothing (shows nothing) otherwise.
     */
    @JvmStatic
    fun recommendAfterAdding(context: Context, container: Container, exe: File) = check(context, container, exe, false)

    /** The game's exe on the phone: a Unix path as written by the file manager, or C:\… / D:\… mapped through the container. */
    @JvmStatic
    fun exeOf(shortcut: com.winlator.cmod.container.Shortcut): File? = GameFiles.executable(shortcut)

    /** The game page's button: what this game needs, installed or not. */
    @JvmStatic
    fun showForGame(context: Context, container: Container, exe: File?) {
        if (exe == null || !exe.isFile) { show(context, container); return }
        check(context, container, exe, true)
    }

    private fun check(context: Context, container: Container, exe: File, always: Boolean) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (always) Toast.makeText(context, uiStr(R.string.l_wc_checking_what_1_s_needs, exe.name), Toast.LENGTH_SHORT).show()
        Thread {
            val recs = runCatching { recommendations(context, container, exe, always) }.getOrNull()
            main.post {
                runCatching {
                    when {
                        recs == null -> if (always) open(context, container, null, emptyList())
                        recs.isNotEmpty() -> open(context, container, exe, recs)
                        always -> { Toast.makeText(context, uiStr(R.string.l_wc_1_s_no_extra_components_found, exe.name), Toast.LENGTH_LONG).show(); open(context, container, null, emptyList()) }
                        else -> Toast.makeText(context, uiStr(R.string.l_wc_windows_components_nothing_missing_for_1, exe.name), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    /** What [exe] needs (its imports, its folders' redistributables); null when the catalog can't be read. */
    private fun recommendations(context: Context, container: Container, exe: File, withInstalled: Boolean): List<DependencyDetector.Recommendation>? {
        val catalog = ComponentCatalog.load().associateBy { it.name }
        if (catalog.isEmpty()) return null
        val have = installedNames(context, container)
        val imports = runCatching { GameImports.detect(exe) }.getOrDefault(emptyList())
        val folder = if (withInstalled) runCatching { DependencyDetector.detectForExe(exe) }.getOrDefault(emptyList()) else emptyList()
        val available = catalog.filterValues { ComponentInstaller.isInstallable(it) }.keys
        return DependencyDetector.selectForGame(imports, folder, available).filter { r ->
            withInstalled || !DependencyDetector.isSatisfied(r.componentName, have)
        }
    }

    private fun installedNames(context: Context, container: Container): Set<String> =
        ComponentInstallRecords.verified(context, container) + PrefixInstalledDetector.detect(container)

    private fun open(
        context: Context,
        container: Container,
        exe: File?,
        recs: List<DependencyDetector.Recommendation>,
        paneBounds: Rect? = null
    ) {
        val dialog = ComponentDialog(context)
        val host = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<LifecycleOwner>().firstOrNull() ?: dialog
        dialog.showEdgeToEdge(transparentBackground = true) {
            val current by activeInstall.collectAsState()
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            val sheetContent: @Composable () -> Unit = {
                MotionSheetContent(
                    onDismissRequest = dialog::dismiss,
                    dismissEnabled = current?.containerId != container.id,
                    side = landscape,
                    showCloseButtonInSideSheet = false
                ) { sheet ->
                    ComponentsScreen(container, exe, recs, host.lifecycle, current, landscape, sheet::close)
                }
            }
            if (landscape) {
                LandscapeSheetPane(paneBounds, 132.dp, content = sheetContent)
            } else Box(Modifier.fillMaxSize().imePadding()) { sheetContent() }
        }
    }
}

private class InstallJob(val containerId: Int, val name: String) {
    val progress = MutableStateFlow(0f)
    val stage = MutableStateFlow("")
    val setup = MutableStateFlow<ComponentExecInstaller.Setup?>(null)
}

// A batch keeps using the same download slot even if the dialog is disposed.
private val installScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private val activeInstall = MutableStateFlow<InstallJob?>(null)

@Composable
private fun ComponentsScreen(container: Container, exe: File?, recs: List<DependencyDetector.Recommendation>,
                             lifecycle: Lifecycle, current: InstallJob?, landscape: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<List<Component>?>(null) }
    var installed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var onlyInstalled by remember { mutableStateOf(false) }
    val job = current?.takeIf { it.containerId == container.id }
    val busy = current != null
    val selected = remember(recs) {
        mutableStateListOf<String>().apply {
            addAll(recs.filter { it.kind == DependencyDetector.Kind.IMPORT }.map { it.componentName })
        }
    }

    suspend fun refreshInstalled() {
        installed = withContext(Dispatchers.IO) {
            ComponentInstallRecords.verified(context, container) + PrefixInstalledDetector.detect(container)
        }
    }

    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) {
            val loaded = runCatching { ComponentCatalog.load() }.getOrDefault(emptyList())
            runCatching { ComponentPrograms.registerRecorded(container, ComponentInstallRecords.verified(context, container), loaded) }
                .onFailure { android.util.Log.w("WindowsComponents", "Registering installed components", it) }
            loaded
        }
        failed = list.isEmpty()
        catalog = list
    }

    val revision by ComponentExecInstaller.revision.collectAsState()
    LaunchedEffect(revision, job == null) {
        if (job == null) refreshInstalled()
    }

    val setup = job?.setup?.collectAsState()?.value
    LaunchedEffect(setup, lifecycle) {
        if (setup == null) return@LaunchedEffect
        // Android may suppress an Activity started from the background. Launch Wine on return.
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (activeInstall.value?.setup?.value !== setup) return@LaunchedEffect
        activeInstall.value = null
        runCatching { ComponentExecInstaller.launch(context, setup) }
            .onFailure { Toast.makeText(app, it.message ?: setup.name, Toast.LENGTH_LONG).show() }
    }

    fun launchSetup(component: Component) {
        if (activeInstall.value != null) return
        val install = InstallJob(container.id, component.name)
        activeInstall.value = install
        installScope.launch {
            val key = "wincomp:${component.name}"
            val label = DependencyDetector.labelOf(component.name)
            DownloadTracker.beginComponent(app, key, label)
            ComponentDownload.trackKey = key
            try {
                install.setup.value = withContext(Dispatchers.IO) { ComponentExecInstaller.prepare(container, component) }
            } catch (e: Exception) {
                val message = if (DownloadTracker.isCancelled(key)) uiStr(R.string.l_wc_1_s_cancelled, label)
                              else e.message ?: label
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                ComponentDownload.trackKey = null
                DownloadTracker.finish(key)
                if (install.setup.value == null) activeInstall.value = null
            }
        }
    }

    suspend fun installComponents(components: List<Component>, archives: OfflineComponentInstaller.Archives?): List<String> {
        val out = ArrayList<String>()
        for (c in components) {
            val name = c.name
            val label = DependencyDetector.labelOf(name)
            val j = InstallJob(container.id, name).also { activeInstall.value = it }
            val key = "wincomp:$name"
            DownloadTracker.beginComponent(app, key, label)
            ComponentDownload.trackKey = key
            try {
                val error = withContext(Dispatchers.IO) {
                    runCatching {
                        ComponentInstaller.install(app, container, c, { f -> j.progress.value = f }, archives) { s -> j.stage.value = s }
                    }.getOrElse { it.message ?: it.javaClass.simpleName }
                }
                if (DownloadTracker.isCancelled(key)) {
                    out += uiStr(R.string.l_wc_1_s_cancelled, label)
                    break
                }
                if (error == null) {
                    withContext(Dispatchers.IO) { ComponentInstallRecords.add(app, container.id, name) }
                    out += uiStr(R.string.l_wc_1_s_installed, label)
                } else out += "$label: $error"
            } finally {
                ComponentDownload.trackKey = null
                DownloadTracker.finish(key)
            }
        }
        return out
    }

    /** Installs [names] in order and releases any archives shared by them. */
    fun install(names: List<String>) {
        if (activeInstall.value != null) return
        val byName = catalog.orEmpty().associateBy { it.name }
        val components = names.mapNotNull(byName::get)
        val first = components.firstOrNull() ?: return
        activeInstall.value = InstallJob(container.id, first.name)
        installScope.launch {
            var archives: OfflineComponentInstaller.Archives? = null
            try {
                if (components.size > 1) archives = withContext(Dispatchers.IO) {
                    runCatching {
                        OfflineComponentInstaller.Archives(Files.createTempDirectory(app.cacheDir.toPath(), "wincomp-archives-").toFile())
                    }.getOrNull()
                }
                val lines = installComponents(components, archives)
                if (lines.isNotEmpty()) Toast.makeText(app, lines.joinToString("\n"), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(app, e.message ?: first.name, Toast.LENGTH_LONG).show()
            } finally {
                try {
                    withContext(Dispatchers.IO) { archives?.close() }
                } finally {
                    activeInstall.value = null
                }
            }
        }
    }

    val search: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            query, { query = it }, modifier, singleLine = true, shape = MaterialTheme.shapes.medium,
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text("vcredist, dotnet, d3dx9, physx…", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = if (landscape) 4.dp else 0.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (landscape) Arrangement.spacedBy(8.dp) else Arrangement.Start
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (exe != null) uiStr(R.string.l_wc_components_this_game_needs) else uiStr(R.string.l_lib_windows_components),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = if (landscape) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                Text(container.name + (exe?.let { " · " + it.name } ?: ""), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (landscape) search(Modifier.weight(1.3f))
            IconButton(enabled = job == null, onClick = close) { Icon(Icons.Outlined.Close, uiStr(R.string.l_qm_close)) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(.5f))
        job?.let { j ->
            val stage by j.stage.collectAsState()
            val progress by j.progress.collectAsState()
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(uiStr(R.string.l_wc_installing_1_s, DependencyDetector.labelOf(j.name)), fontWeight = FontWeight.SemiBold)
                if (stage.isNotBlank()) Text(stage, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.size(6.dp))
                val key = "wincomp:${j.name}"
                val dl = DownloadTracker.states[key]
                // Downloading: bar with pause / resume / cancel; then the install steps' progress.
                if (dl != null && !dl.installing) DownloadProgress(key)
                else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }

        val list = catalog
        if (list == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        if (failed) {
            Text(uiStr(R.string.l_wc_couldn_t_load_the_component_list), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (recs.isNotEmpty()) {
                item {
                    Text(uiStr(R.string.l_wc_found_in_the_game_s_exe),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(recs, key = { "rec-" + it.componentName }) { r ->
                    val done = DependencyDetector.isSatisfied(r.componentName, installed)
                    Row(Modifier.fillMaxWidth().clickable(enabled = !done && !busy) {
                        if (r.componentName in selected) selected.remove(r.componentName) else selected.add(r.componentName)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = done || r.componentName in selected, enabled = !done && !busy,
                            onCheckedChange = { if (it) selected.add(r.componentName) else selected.remove(r.componentName) })
                        Column(Modifier.weight(1f)) {
                            Text(r.label, fontWeight = FontWeight.SemiBold)
                            Text(if (done) uiStr(R.string.l_wc_installed) else r.reason, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val todo = selected.filterNot { DependencyDetector.isSatisfied(it, installed) }
                        Button(enabled = !busy && todo.isNotEmpty(), onClick = { install(todo) }) {
                            Text(uiStr(R.string.l_wc_install_selected_1_s, todo.size))
                        }
                        TextButton(enabled = job == null, onClick = close) { Text(uiStr(R.string.l_wc_not_now)) }
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(.5f)) }
                item { Text(uiStr(R.string.l_wc_all_components), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            } else item {
                Text(uiStr(R.string.l_wc_installed_straight_into_this_container_without),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!landscape) item { search(Modifier.fillMaxWidth()) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectionFilterChip(useAppearanceEffects = true, shape = MaterialTheme.shapes.medium, selected = !onlyInstalled, onClick = { onlyInstalled = false }, label = { Text(uiStr(R.string.l_lib_all)) })
                    SelectionFilterChip(useAppearanceEffects = true, shape = MaterialTheme.shapes.medium, selected = onlyInstalled, onClick = { onlyInstalled = true }, label = { Text(uiStr(R.string.l_wc_installed_1_s, installed.size)) })
                }
            }
            val shown = list.filter { c ->
                (!onlyInstalled || c.name in installed) && (query.isBlank() || c.name.contains(query, true) ||
                    c.description.contains(query, true) || DependencyDetector.labelOf(c.name).contains(query, true))
            }.sortedWith(compareByDescending<Component> { it.name in installed }.thenBy { DependencyDetector.orderOf(it.name) }.thenBy { it.name.lowercase() })
            items(shown, key = { it.name }) { c ->
                val nativeSetup = ComponentExecInstaller.supports(c) && !ComponentInstaller.isInstallable(c)
                ComponentRow(c, c.name in installed, !busy, nativeSetup,
                    install = {
                        if (nativeSetup) launchSetup(c)
                        else install(listOf(c.name))
                    },
                    remove = {
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                runCatching {
                                    val plan = ComponentUninstaller.plan(context, container, c.name, installed, list.associateBy { it.name })
                                    ComponentUninstaller.uninstall(context, container, plan)
                                }.getOrElse { ComponentUninstaller.Outcome.Failed(it.message ?: "failed") }
                            }
                            when (outcome) {
                                is ComponentUninstaller.Outcome.Removed -> Toast.makeText(context, uiStr(R.string.l_wc_1_s_removed, c.name), Toast.LENGTH_SHORT).show()
                                is ComponentUninstaller.Outcome.Failed -> Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                else -> {}
                            }
                            refreshInstalled()
                        }
                    })
            }
        }
    }
}

@Composable
private fun ComponentRow(c: Component, installed: Boolean, idle: Boolean, nativeSetup: Boolean, install: () -> Unit, remove: () -> Unit) {
    val blocked = if (nativeSetup) null else remember(c) { ComponentInstaller.blockedReason(c) }
    Surface(modifier = Modifier.appearanceSurfaceEffect(MaterialTheme.shapes.medium), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, if (installed) MaterialTheme.colorScheme.primary.copy(.45f) else MaterialTheme.colorScheme.outlineVariant))) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val label = DependencyDetector.labelOf(c.name)
                Text(if (label != c.name) "$label · ${c.name}" else c.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (c.description.isNotBlank()) Text(c.description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!installed && blocked != null) Text(if (blocked.contains("installer step")) uiStr(R.string.l_wc_needs_its_own_setup_not_yet) else blocked,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (!installed && nativeSetup) Text(uiStr(R.string.l_wc_setup_opens_wine),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            when {
                installed -> TextButton(enabled = idle, onClick = remove) { Text(uiStr(R.string.l_ctr_remove)) }
                blocked == null -> OutlinedButton(enabled = idle, onClick = install) { Text(uiStr(R.string.l_ob_install)) }
            }
        }
    }
}
