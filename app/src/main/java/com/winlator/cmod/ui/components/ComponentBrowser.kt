package com.winlator.cmod.ui.components

import androidx.compose.material3.minimumInteractiveComponentSize
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import com.winlator.cmod.ui.L10nDict
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.WineBar
import androidx.compose.material3.ButtonDefaults
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.theme.ThemedButton
import com.winlator.cmod.ui.theme.ThemedTextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.contents.DriverSource
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.core.DriverNames
import com.winlator.cmod.core.GpuProfile
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.LocalInstalls
import com.winlator.cmod.core.MaliCompat
import com.winlator.cmod.core.VersionGroups
import com.winlator.cmod.ui.settings.EditDriverSourceDialog
import com.winlator.cmod.ui.settings.DriverSourceActionsDialog
import com.winlator.cmod.ui.settings.RemoveDriverSourceDialog

/** One installable or installed component as the browser shows it. */
data class BrowserItem(
    val id: String,
    /** Internal type: "AdrenoTools", "Wine", "Proton", "DXVK", "VKD3D", "FEXCore", "Box64", "WOWBox64". */
    val type: String,
    val name: String,
    /** Who publishes it (driver author / content source); null for installed-only items. */
    val author: String?,
    val installed: Boolean,
    val removable: Boolean = installed,
    val inUse: Boolean = false,
    /** LocalInstalls key ("type|name"): marks items the user installed from their own files. */
    val localKey: String? = null,
    /** Extra details line pieces, e.g. "Mali / Exynos only" for a wrapper. */
    val details: List<String> = emptyList(),
    val driverSourceId: String? = null
) {
    internal val authorKey: String?
        get() = driverSourceId ?: author?.let { "content:$it" }
}

/** A section of the browser: one or more internal types under a user-facing name. */
data class ComponentType(val key: String, val title: String, val icon: ImageVector, val types: Set<String>) {
    val isGpuDriver get() = key == GPU_DRIVER
    val isWrapper get() = key == WRAPPER
    fun matches(item: BrowserItem) = item.type in types
}

const val GPU_DRIVER = "AdrenoTools"
const val WRAPPER = "Wrapper"

val ALL_COMPONENT_TYPES = listOf(
    ComponentType(GPU_DRIVER, "GPU driver", Icons.Outlined.DeveloperBoard, setOf(GPU_DRIVER)),
    ComponentType(WRAPPER, "Wrapper", Icons.Outlined.Hub, setOf(WRAPPER)),
    ComponentType("wine", "Wine & Proton", Icons.Outlined.WineBar, setOf("Wine", "Proton")),
    ComponentType("DXVK", "DXVK", Icons.Outlined.Layers, setOf("DXVK")),
    ComponentType("VKD3D", "VKD3D", Icons.Outlined.Layers, setOf("VKD3D")),
    ComponentType("FEXCore", "FEXCore", Icons.Outlined.Memory, setOf("FEXCore")),
    ComponentType("Cross86", "Cross86", Icons.Outlined.Memory, setOf("Cross86")),
    ComponentType("Box64", "Box64", Icons.Outlined.Memory, setOf("Box64")),
    ComponentType("WOWBox64", "WOWBox64", Icons.Outlined.Memory, setOf("WOWBox64")),
)

internal fun componentTypeIcon(key: String): ImageVector = ALL_COMPONENT_TYPES.first { it.key == key }.icon

/** User-facing name of an internal type ("AdrenoTools" -> "GPU driver"). */
fun componentTypeTitle(type: String): String = L10nDict.t(
    ALL_COMPONENT_TYPES.firstOrNull { type in it.types && it.types.size == 1 }?.title
        ?: if (type == GPU_DRIVER) "GPU driver" else type)

private const val AUTHOR_ALL = "filter:all"
private const val AUTHOR_INSTALLED = "filter:installed"
private const val AUTHOR_MY_FILES = "filter:my-files"
private const val ADD_AUTHOR = "action:add-source"

/**
 * Download / manage screen for components.
 *
 * Without [initialType]: a vertical list of types first; tapping one opens it.
 * Inside a type: the title, a horizontal author selector under it, then the versions.
 * The menu button on the left switches to another type; with a single type it's hidden.
 */
@Composable
fun ComponentBrowser(
    items: List<BrowserItem>,
    loading: Boolean,
    onClose: () -> Unit,
    onInstall: (BrowserItem) -> Unit,
    onRemove: (BrowserItem) -> Unit,
    onLocalPackage: (ComponentType) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Components",
    subtitle: String = "Download and manage drivers and runtimes.",
    types: List<ComponentType> = ALL_COMPONENT_TYPES,
    initialType: String? = null,
    busyIds: Set<String> = emptySet(),
    busyLabel: String? = null,
    busyProgress: Int = -1,
    /** DownloadTracker key of an item: a bar with pause / cancel while it downloads. */
    downloadKey: (BrowserItem) -> String? = { null },
    typeHeader: @Composable (ComponentType) -> Unit = {}
) {
    val context = LocalContext.current
    val profile = GpuProfileManager.current(context)
    val sourcesRevision = DriverSources.revision.intValue
    val visible = remember(items, profile, sourcesRevision) {
        // Each driver author is for one GPU family: Turnip / Qualcomm for Adreno, PanVK for Mali.
        val sources = DriverSources.all(context).associateBy { it.id }
        // A saved edit is reflected while the catalog refreshes. Installed files outlive their source.
        val currentItems = items.mapNotNull { item ->
            val sourceId = item.driverSourceId ?: return@mapNotNull item
            val source = sources[sourceId]
            when {
                source != null -> if (source.name == item.author) item else item.copy(author = source.name)
                item.installed -> item.copy(author = null, driverSourceId = null)
                else -> null
            }
        }
        when (profile) {
            GpuProfile.ADRENO -> currentItems.filter {
                val gpu = sources[it.driverSourceId]?.gpu
                it.installed || it.type != GPU_DRIVER || (gpu != "mali" && gpu != "xclipse")
            }
            GpuProfile.MALI -> currentItems.filter {
                it.inUse || it.type == WRAPPER ||
                    (it.type == GPU_DRIVER && sources[it.driverSourceId]?.gpu == "mali") ||
                    MaliCompat.fits(context, it.type, it.name)
            }
            GpuProfile.UNIVERSAL -> currentItems
        }
    }
    var currentKey by rememberSaveable { mutableStateOf(initialType) }
    val current = types.firstOrNull { it.key == currentKey }
    val canGoToList = initialType == null && types.size > 1

    BackHandler(enabled = current != null && canGoToList) { currentKey = null }

    Column(modifier.fillMaxSize()) {
        if (current == null) {
            TypeList(title, subtitle, types, visible, loading, onClose) { currentKey = it.key }
        } else {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = drawerState.isOpen,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.74f).dp.coerceAtMost(284.dp)),
                        drawerContainerColor = MaterialTheme.colorScheme.background
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                Text(L10nDict.t(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                            }
                            items(types, key = { it.key }) { t ->
                                TypeCard(t, visible, loading, selected = t.key == current.key, compact = true) {
                                    currentKey = t.key
                                    scope.launch { drawerState.close() }
                                }
                            }
                        }
                    }
                }
            ) {
            TypePage(
                onOpenMenu = { scope.launch { drawerState.open() } },
                type = current,
                types = types,
                items = visible.filter { current.matches(it) },
                loading = loading,
                busyIds = busyIds,
                busyLabel = busyLabel,
                busyProgress = busyProgress,
                downloadKey = downloadKey,
                onSwitchType = { currentKey = it.key },
                onClose = { if (canGoToList) currentKey = null else onClose() },
                onInstall = onInstall,
                onRemove = onRemove,
                onLocalPackage = { onLocalPackage(current) },
                header = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (profile == GpuProfile.MALI) MaliNotice(
                            hidden = items.count { current.matches(it) } - visible.count { current.matches(it) },
                            gpuDriver = current.isGpuDriver
                        )
                        typeHeader(current)
                    }
                }
            )
            }
        }
    }
}

@Composable
private fun TypeList(
    title: String,
    subtitle: String,
    types: List<ComponentType>,
    items: List<BrowserItem>,
    loading: Boolean,
    onClose: () -> Unit,
    onOpen: (ComponentType) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            TabHeading(L10nDict.t(title), maxLines = 2) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, uiStr(R.string.l_qm_close)) }
            }
            Text(L10nDict.t(subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
        }
        items(types, key = { it.key }) { type ->
            TypeCard(type, items, loading, selected = false) { onOpen(type) }
        }
    }
}

/** A component type as a card: icon, title, "N installed · M available". Used by the list and the side drawer. */
@Composable
private fun TypeCard(type: ComponentType, items: List<BrowserItem>, loading: Boolean, selected: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val ofType = items.filter { type.matches(it) }
    val installed = ofType.count { it.installed }
    val available = ofType.count { !it.installed }
    val scheme = MaterialTheme.colorScheme
    ChoiceSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = if (selected) scheme.secondaryContainer else scheme.surface,
        border = scheme.selectionTileBorder(selected)
    ) {
        Row(Modifier.padding(if (compact) 10.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(if (compact) 32.dp else 42.dp).background(scheme.surfaceVariant, MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center
            ) { Icon(type.icon, null, tint = if (selected) scheme.primary else scheme.onSurface) }
            Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Text(L10nDict.t(type.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (!compact) Text(
                    if (loading && ofType.isEmpty()) uiStr(R.string.l_qm_loading) else uiStr(R.string.l_cb_1_s_installed_2_s_available, installed, available),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (selected) Icon(Icons.Outlined.Check, null, tint = scheme.primary)
        }
    }
}

@Composable
private fun TypePage(
    onOpenMenu: () -> Unit,
    type: ComponentType,
    types: List<ComponentType>,
    items: List<BrowserItem>,
    loading: Boolean,
    busyIds: Set<String>,
    busyLabel: String?,
    busyProgress: Int,
    downloadKey: (BrowserItem) -> String?,
    onSwitchType: (ComponentType) -> Unit,
    onClose: () -> Unit,
    onInstall: (BrowserItem) -> Unit,
    onRemove: (BrowserItem) -> Unit,
    onLocalPackage: () -> Unit,
    header: @Composable () -> Unit
) {
    val context = LocalContext.current
    val sourcesRev = DriverSources.revision.intValue
    var author by rememberSaveable(type.key) { mutableStateOf(AUTHOR_ALL) }
    var adding by remember(type.key) { mutableStateOf(false) }
    var managing by remember(type.key) { mutableStateOf<DriverSource?>(null) }
    var editing by remember(type.key) { mutableStateOf<DriverSource?>(null) }
    var removing by remember(type.key) { mutableStateOf<DriverSource?>(null) }

    var pendingDriver by remember(type.key) { mutableStateOf<String?>(null) }
    fun remove(item: BrowserItem) {
        item.localKey?.let { LocalInstalls.forget(context, it) }
        onRemove(item)
    }
    pendingDriver?.let { id ->
        val driver = items.firstOrNull { it.id == id && it.installed && it.removable && !it.inUse }
        if (driver != null) AppearanceAlertDialog(
            onDismissRequest = { pendingDriver = null },
            icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(uiStr(R.string.delete_gpu_driver_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(driver.name, fontWeight = FontWeight.SemiBold)
                            driver.author?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Text(uiStr(R.string.l_dd_the_driver_files_are_removed_containers))
                }
            },
            dismissButton = {
                ThemedTextButton(onClick = { pendingDriver = null }) { Text(uiStr(R.string.l_qm_cancel)) }
            },
            confirmButton = {
                ThemedButton(enabled = busyIds.isEmpty(), onClick = {
                    pendingDriver = null
                    remove(driver)
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)) { Text(uiStr(R.string.l_set_delete)) }
            }
        )
    }

    val localRev = LocalInstalls.revision.intValue
    val myFiles = remember(items, localRev) {
        items.filter { it.installed && LocalInstalls.contains(context, it.localKey) }.map { it.id }.toSet()
    }

    val customSources = remember(sourcesRev, type.key) {
        DriverSources.custom(context).filter { it.category == type.key }
    }
    val authors = remember(items, type.key, sourcesRev, myFiles) {
        linkedMapOf(AUTHOR_ALL to "All").apply {
            if (items.any { it.installed }) put(AUTHOR_INSTALLED, "Installed")
            if (type.isGpuDriver) {
                DriverSources.sortForGpu(context, DriverSources.forProfile(context)).forEach { put(it.id, it.name) }
            }
            items.filterNot { it.installed }.forEach { item ->
                item.authorKey?.let { id -> putIfAbsent(id, item.author ?: id) }
            }
            customSources.forEach { put(it.id, it.name) }
            if (myFiles.isNotEmpty()) put(AUTHOR_MY_FILES, "My files")
        }
    }
    val selectedAuthor = if (author in authors) author else AUTHOR_ALL
    val selectedAuthorLabel = authors[selectedAuthor].orEmpty()
    val shown = when (selectedAuthor) {
        AUTHOR_ALL -> items
        AUTHOR_INSTALLED -> items.filter { it.installed }
        AUTHOR_MY_FILES -> items.filter { it.id in myFiles }
        else -> items.filter { it.authorKey == selectedAuthor }
    }
    val installedTop = if (selectedAuthor != AUTHOR_INSTALLED && selectedAuthor != AUTHOR_MY_FILES)
        shown.filter { it.installed } else emptyList()
    val splitList = installedTop.isNotEmpty() && shown.any { !it.installed }
    // Inside one author the author line would only repeat the selection.
    val showAuthorLine = selectedAuthor == AUTHOR_ALL || selectedAuthor == AUTHOR_INSTALLED

    // Runtimes and translators: one row per family (newest), other versions in the expandable group
    // (FEX: one row per version, its PPA / unix variants in the expandable group).
    // GPU drivers: one row per build of an author ("Turnip v27.0.0 R2"), its variants
    // (OneUI fix, Adreno 710–720, Test…) in the expandable group. Wrappers stay a plain list.
    var openGroups by remember(type.key) { mutableStateOf(setOf<String>()) }
    val blocks = remember(shown, type.key) {
        when {
            type.isWrapper -> shown.map { it.id to listOf(it) }
            type.isGpuDriver -> shown
                .groupBy { "${it.authorKey.orEmpty()}|" + DriverNames.parse(it.name).title.lowercase() }
                .map { (key, members) -> key to members.sortedBy { DriverNames.parse(it.name).tags.size } }
            else -> VersionGroups.arrange(shown, { it.type }, { it.name }, { it.installed })
        }
    }

    val card: @Composable (BrowserItem, GroupToggle?) -> Unit = { item, group ->
        ItemCard(
            group = group,
            item = item,
            gpuDriver = type.isGpuDriver,
            fromFile = item.id in myFiles,
            showAuthor = showAuthorLine,
            busy = item.id in busyIds,
            locked = busyIds.isNotEmpty() && item.id !in busyIds,
            busyLabel = busyLabel,
            busyProgress = busyProgress,
            downloadKey = downloadKey(item),
            onInstall = onInstall,
            onRemove = {
                if (type.isGpuDriver) pendingDriver = it.id else remove(it)
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            TabHeading(L10nDict.t(type.title), maxLines = 2) {
                if (types.size > 1) {
                    IconButton(onClick = onOpenMenu) { Icon(Icons.Outlined.Menu, uiStr(R.string.l_cb_component_types)) }
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, uiStr(R.string.l_qm_close)) }
            }
        }

        // Author selector, scrolls sideways.
        if (authors.isNotEmpty()) LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(authors.entries.toList(), key = { it.key }) { (id, name) ->
                val custom = customSources.firstOrNull { it.id == id }
                AuthorChip(
                    label = name,
                    icon = if (custom != null) Icons.Outlined.CloudDownload else null,
                    selected = id == selectedAuthor,
                    onClick = { author = id },
                    onLongClick = custom?.let { { managing = it } }
                )
            }
            if (type.key != "Cross86") item(key = ADD_AUTHOR) {
                AuthorChip(label = "Add", icon = Icons.Outlined.Add, selected = false, onClick = { adding = true })
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "local") {
                OutlinedButton(onClick = onLocalPackage, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.FileOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            type.isGpuDriver -> uiStr(R.string.l_cb_install_driver_from_file_zip)
                            type.isWrapper -> uiStr(R.string.l_cb_install_wrapper_from_file_tzst)
                            else -> uiStr(R.string.l_wrp_install_from_file)
                        }
                    )
                }
            }
            item(key = "header") { header() }
            when {
                shown.isNotEmpty() -> {
                    if (splitList) {
                        item(key = "h-installed") { SectionLabel("Installed") }
                        items(installedTop, key = { "top:" + it.id }) { item -> card(item, null) }
                        item(key = "h-all") { SectionLabel(if (selectedAuthor == AUTHOR_ALL) "All" else selectedAuthorLabel) }
                    }
                    blocks.forEach { (family, members) ->
                        val head = members.first()
                        val rest = members.drop(1)
                        val isOpen = family in openGroups
                        item(key = head.id) {
                            card(head, if (rest.isEmpty()) null else GroupToggle(
                                more = rest.size,
                                installed = rest.count { it.installed },
                                expanded = isOpen,
                                onToggle = { openGroups = if (isOpen) openGroups - family else openGroups + family }
                            ))
                        }
                        if (isOpen) items(rest, key = { it.id }) { item ->
                            Box(Modifier.padding(start = 18.dp)) { card(item, null) }
                        }
                    }
                }
                else -> Unit
            }
            when {
                shown.isNotEmpty() -> Unit
                loading -> item(key = "loading") { Hint(uiStr(R.string.l_cb_loading_the_list)) }
                selectedAuthor == AUTHOR_ALL || selectedAuthor == AUTHOR_INSTALLED || selectedAuthor == AUTHOR_MY_FILES ->
                    item(key = "empty") { Hint(uiStr(R.string.l_cb_nothing_here_yet)) }
                else -> item(key = "empty") {
                    Hint(uiStr(R.string.l_cb_no_saved_list_from_1_s, selectedAuthorLabel))
                }
            }
        }
    }

    if (adding) EditDriverSourceDialog(category = type.key, onDismiss = { adding = false }, onSaved = { author = it.id })
    managing?.let { source ->
        DriverSourceActionsDialog(
            source,
            onDismiss = { managing = null },
            onEdit = { managing = null; editing = source },
            onRemove = { managing = null; removing = source }
        )
    }
    editing?.let { source -> EditDriverSourceDialog(source, onDismiss = { editing = null }, onSaved = {}) }
    removing?.let { RemoveDriverSourceDialog(it, onDismiss = { removing = null }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AuthorChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: ImageVector? = null
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.minimumInteractiveComponentSize().appearanceSurfaceEffect(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.primary else scheme.surface,
        contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
        border = appearanceBorder(scheme.selectionTileBorder(selected))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(L10nDict.t(label), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** A family row: how many other versions it hides and whether they're shown. */
private class GroupToggle(val more: Int, val installed: Int, val expanded: Boolean, val onToggle: () -> Unit)

@Composable
private fun ItemCard(
    group: GroupToggle?,
    item: BrowserItem,
    gpuDriver: Boolean,
    fromFile: Boolean,
    showAuthor: Boolean,
    busy: Boolean,
    locked: Boolean,
    busyLabel: String?,
    busyProgress: Int,
    downloadKey: String?,
    onInstall: (BrowserItem) -> Unit,
    onRemove: (BrowserItem) -> Unit
) {
    val tracked = busy && downloadKey != null && com.winlator.cmod.core.DownloadTracker.states[downloadKey] != null
    Surface(
        Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth().then(if (group == null) Modifier else Modifier.clickable(
                onClickLabel = uiStr(if (group.expanded) R.string.l_cb_hide_versions else R.string.l_cb_show_versions),
                onClick = group.onToggle)), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Extension, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    // GPU drivers: clean title + what the build is for ("OneUI fix · Adreno 710–720").
                    val parsed = remember(item.name, gpuDriver) { if (gpuDriver) DriverNames.parse(item.name) else null }
                    Text(parsed?.title ?: VersionGroups.title(item.name, item.type), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val details = buildList {
                        parsed?.tags?.let { addAll(it) }
                        if (parsed == null) VersionGroups.note(item.name)?.let { add(it) }
                        addAll(item.details)
                        if (fromFile) add(uiStr(R.string.l_cb_from_your_files))
                        if (item.inUse) add(uiStr(R.string.l_ob_in_use))
                        else if (item.installed && isEmpty()) add(uiStr(R.string.l_wc_installed))
                        if (showAuthor && !item.installed) item.author?.let { add(it) }
                    }.joinToString(" · ")
                    val status = when {
                        tracked -> details
                        busy && busyProgress >= 0 -> "${busyLabel ?: uiStr(R.string.l_ob_installing)} • $busyProgress%"
                        busy -> busyLabel ?: uiStr(R.string.l_ob_working)
                        else -> details
                    }
                    if (status.isNotEmpty()) {
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (group != null) {
                        Text(
                            if (group.expanded) uiStr(R.string.l_cb_hide_versions) else VersionGroups.moreLabel(group.more) + if (group.installed > 0) uiStr(R.string.l_cb_1_s_installed, group.installed) else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                when {
                    tracked -> {}
                    busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    item.installed && item.removable -> OutlinedButton(onClick = { onRemove(item) }, enabled = !locked && !item.inUse) {
                        Icon(Icons.Outlined.DeleteOutline, null)
                        Spacer(Modifier.width(5.dp))
                        Text(if (item.inUse) uiStr(R.string.l_ob_in_use) else uiStr(R.string.l_set_delete))
                    }
                    !item.installed -> OutlinedButton(onClick = { onInstall(item) }, enabled = !locked) { Text(uiStr(R.string.l_lbl_download)) }
                    else -> Icon(Icons.Outlined.Check, null)
                }
            }
            if (tracked) {
                Spacer(Modifier.height(6.dp))
                DownloadProgress(downloadKey)
            } else if (busy) {
                Spacer(Modifier.height(9.dp))
                if (busyProgress >= 0) {
                    LinearProgressIndicator(progress = { busyProgress.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        L10nDict.t(text).uppercase(),
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun MaliNotice(hidden: Int, gpuDriver: Boolean) {
    if (hidden == 0) return
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = scheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Text(
            uiStr(if (gpuDriver) R.string.l_cb_1_s_turnip_adreno_drivers_hidden else R.string.l_cb_1_s_adreno_only_versions_hidden, hidden),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}
