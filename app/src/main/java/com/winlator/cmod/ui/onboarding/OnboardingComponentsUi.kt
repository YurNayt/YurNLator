package com.winlator.cmod.ui.onboarding

import com.winlator.cmod.ui.theme.defaultActionShape
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.components.CategoryTile
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import com.winlator.cmod.core.LocalInstalls
import com.winlator.cmod.ui.components.BrowserItem
import com.winlator.cmod.ui.components.ComponentBrowser
import com.winlator.cmod.ui.components.componentTypeTitle
import com.winlator.cmod.ui.components.rememberWrapperItems
import com.winlator.cmod.ui.components.WrapperItems
import com.winlator.cmod.contents.WrapperManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import com.winlator.cmod.ui.settings.rememberCross86Importer
import com.winlator.cmod.core.Cross86Import
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.container.ContainerManager
import androidx.compose.material3.TextButton
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.contents.ContentFileImport
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.core.ProtonPackageManager
import com.winlator.cmod.ui.components.DownloadProgress

private val bundledRuntimeId = "bundled:${ProtonPackageManager.DEFAULT_IDENTIFIER}"
private val bundledRuntimeName = ProtonPackageManager.getPackage(ProtonPackageManager.DEFAULT_IDENTIFIER)?.title
    ?: "Proton 11.0-1 arm64ec"

private val componentCategories = listOf(
    "Recommended", "Wine & Proton", "DXVK", "VKD3D", "FEXCore", "Box64", "WOWBox64", "GPU driver"
)

private val latestRecommendedTypes = setOf("DXVK", "VKD3D", "FEXCore", "Box64", "WOWBox64")

private fun compareVersionParts(left: List<Int>, right: List<Int>): Int {
    val count = maxOf(left.size, right.size)
    for (index in 0 until count) {
        val a = left.getOrElse(index) { 0 }
        val b = right.getOrElse(index) { 0 }
        if (a != b) return a.compareTo(b)
    }
    return 0
}

private fun componentVersionParts(type: String, name: String): List<Int> {
    var clean = name.lowercase()
        .replace("arm64ec", "")
        .replace("x86_64", "")

    if (type == "FEXCore") {
        val token = Regex("\\d{6}|\\d{4}(?:\\.\\d+)?").find(clean)?.value.orEmpty()
        val base = token.substringBefore('.')
        val suffix = token.substringAfter('.', "").toIntOrNull()
        return when (base.length) {
            6 -> listOf(
                base.substring(0, 2).toIntOrNull() ?: 0,
                base.substring(2, 4).toIntOrNull() ?: 0,
                base.substring(4, 6).toIntOrNull() ?: 0
            )
            4 -> buildList {
                add(base.substring(0, 2).toIntOrNull() ?: 0)
                add(base.substring(2, 4).toIntOrNull() ?: 0)
                if (suffix != null) add(suffix)
            }
            else -> emptyList()
        }
    }

    if ((type == "Box64" || type == "WOWBox64") && Regex("^0?\\d{3}(?:\\D|$)").containsMatchIn(clean)) {
        val digits = Regex("\\d{3}").find(clean)?.value.orEmpty()
        if (digits.length == 3) {
            return listOf(
                digits.substring(0, 1).toIntOrNull() ?: 0,
                digits.substring(1, 2).toIntOrNull() ?: 0,
                digits.substring(2, 3).toIntOrNull() ?: 0
            )
        }
    }

    if (type == "DXVK" && clean.startsWith("11.1")) {
        clean = "1.1.1" + clean.removePrefix("11.1")
    }

    val token = Regex("\\d+(?:\\.\\d+){0,3}").find(clean)?.value ?: return emptyList()
    return token.split('.').map { it.toIntOrNull() ?: 0 }
}

private fun recommendedComponentIds(all: List<OnboardingComponent>): Set<String> {
    val result = all.filter { it.recommended && it.type !in latestRecommendedTypes }
        .mapTo(linkedSetOf()) { it.id }

    latestRecommendedTypes.forEach { type ->
        all.withIndex()
            .filter { it.value.type == type }
            .maxWithOrNull { left, right ->
                val byVersion = compareVersionParts(
                    componentVersionParts(type, left.value.name),
                    componentVersionParts(type, right.value.name)
                )
                if (byVersion != 0) byVersion else left.index.compareTo(right.index)
            }
            ?.value
            ?.let { result.add(it.id) }
    }
    return result
}

@Composable
internal fun OnboardingComponentsScreen(
    ready: State<Boolean>,
    progress: State<Int>,
    bundledInstalled: State<Boolean>,
    bundledInUse: State<Boolean>,
    all: List<OnboardingComponent>,
    installing: String?,
    installingLabel: String?,
    installingProgress: Int,
    managerMode: Boolean,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    cb: OnboardingCallbacks
) {
    var category by rememberSaveable { mutableStateOf("Recommended") }
    // First launch: no driver downloads (Wrapper / bundled drivers are enough to start).
    // Drivers are downloaded later in the container editor or in Components.
    val categories = remember(managerMode) {
        if (managerMode) componentCategories else componentCategories - "GPU driver"
    }
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val recommendedIds = remember(all) { recommendedComponentIds(all) }
    val visible = remember(all, category, recommendedIds) {
        all.filter {
            when (category) {
                "Recommended" -> it.id in recommendedIds
                "Wine & Proton" -> it.type == "Wine" || it.type == "Proton"
                "GPU driver" -> it.type == "AdrenoTools"
                else -> it.type == category
            }
        }
    }
    val hasInstalledRuntime = bundledInstalled.value || all.any {
        it.installed && (it.type == "Wine" || it.type == "Proton") && !it.runtimeIdentifier.isNullOrBlank()
    }
    val showBundled = category == "Recommended" || category == "Wine & Proton"
    val showLocalInstallProgress = installing == "local" || installing == "driver-local"

    // Settings > Components: the download browser (types list -> versions with an
    // author selector). First launch keeps the simple screen below.
    if (managerMode) {
        val browserItems = remember(all) {
            all.map {
                val localKey = if (it.type == "AdrenoTools") LocalInstalls.key(it.type, it.id.removePrefix("adrenotools:"))
                else LocalInstalls.key(it.type, it.name)
                BrowserItem(it.id, it.type, it.name, it.author, it.installed, it.removable, it.inUse, localKey,
                    driverSourceId = it.driverSourceId)
            }
        }
        // Vulkan wrappers are handled here (WrapperManager), not by the activity.
        val context = androidx.compose.ui.platform.LocalContext.current
        val (importingCross, importCross) = rememberCross86Importer {}
        val removingCross = remember { mutableStateOf<String?>(null) }
        val revisions = remember(ContentFileImport.revision.intValue) { Cross86Runtime.revisions(context) }
        val inUse = produceState<Set<String>?>(null, revisions) {
            if (revisions.any(Cross86Import::local)) value = withContext(Dispatchers.IO) {
                val manager = ContainerManager(context)
                (manager.containers.map { it.emulator } + manager.loadShortcuts().map { it.getExtra("emulator") })
                    .mapNotNull { Cross86Runtime.revision(it) }.toSet()
            }
        }.value
        removingCross.value?.let { id ->
            AppearanceAlertDialog(onDismissRequest = { removingCross.value = null },
                title = { Text(uiStr(R.string.l_ds_remove_1_s, "Cross86 $id")) },
                confirmButton = {
                    TextButton(onClick = {
                        if (Cross86Import.local(id) && inUse != null && id !in inUse &&
                            FileUtils.delete(Cross86Runtime.importRoot(context).resolve(id).toFile())) {
                            LocalInstalls.forget(context, LocalInstalls.key("Cross86", id))
                            ContentFileImport.revision.intValue++
                        }
                        removingCross.value = null
                    }) { Text(uiStr(R.string.remove)) }
                },
                dismissButton = {
                    TextButton(onClick = { removingCross.value = null }) { Text(uiStr(R.string.cancel)) }
                })
        }
        val cross = remember(revisions, inUse) {
            revisions.map { id ->
                BrowserItem("Cross86:$id", "Cross86", id, null, installed = true,
                    removable = Cross86Import.local(id), inUse = inUse == null || id in inUse,
                    localKey = LocalInstalls.key("Cross86", id))
            }
        }
        val wrappers = rememberWrapperItems()
        val wrapperBusy = wrappers.busyIds.isNotEmpty()
        ComponentBrowser(
            items = browserItems + wrappers.items + cross,
            loading = all.isEmpty(),
            onClose = onBack,
            onInstall = { if (wrappers.owns(it)) wrappers.install(it) else cb.onInstall(it.id) },
            onRemove = {
                when {
                    it.type == "Cross86" -> removingCross.value = it.name
                    wrappers.owns(it) -> wrappers.remove(it)
                    else -> cb.onRemove(it.id)
                }
            },
            onLocalPackage = { type ->
                when {
                    type.key == "Cross86" -> importCross()
                    type.isWrapper -> wrappers.importFile()
                    type.isGpuDriver -> cb.onBrowseDriver()
                    else -> cb.onBrowseLocal()
                }
            },
            busyIds = setOfNotNull(installing, if (importingCross) "cross-local" else null) + wrappers.busyIds,
            downloadKey = { if (wrappers.owns(it)) WrapperManager.downloadKey(WrapperItems.wrapperId(it)) else "cmp:" + it.id },
            busyLabel = if (wrapperBusy) uiStr(R.string.l_ob_downloading) else installingLabel,
            busyProgress = if (wrapperBusy) wrappers.progress else installingProgress,
            typeHeader = { type ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showLocalInstallProgress) InstallProgressCard(installingLabel, installingProgress)
                    if (type.key == "wine") {
                        CoreComponentCard(
                            ready = ready,
                            progress = progress,
                            installed = bundledInstalled.value,
                            inUse = bundledInUse.value,
                            busy = installing == bundledRuntimeId,
                            locked = installing != null,
                            onInstall = cb::onInstallBundledRuntime,
                            onRemove = cb::onRemoveBundledRuntime
                        )
                    }
                }
            }
        )
        return
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) {
            Row(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Column(Modifier.weight(.9f).fillMaxHeight()) {
                    Text(uiStr(R.string.l_ob_choose_components), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (managerMode) uiStr(R.string.l_ob_install_and_manage_runtime_versions)
                        else uiStr(R.string.l_ob_install_a_wine_or_proton_layer),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    SourceSelector { cb.onBrowseLocal() }
                    if (showLocalInstallProgress) {
                        Spacer(Modifier.height(10.dp))
                        InstallProgressCard(installingLabel, installingProgress)
                    }
                    Spacer(Modifier.height(10.dp))
                    CategorySelector(category, categories) { category = it }
                    if (category == "GPU driver") {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = { cb.onBrowseDriver() }, modifier = Modifier.fillMaxWidth()) {
                            Text(uiStr(R.string.l_ob_install_local_driver))
                        }
                    }
                    if (showBundled) {
                        Spacer(Modifier.height(12.dp))
                        CoreComponentCard(
                            ready = ready,
                            progress = progress,
                            installed = bundledInstalled.value,
                            inUse = bundledInUse.value,
                            busy = installing == bundledRuntimeId,
                            locked = installing != null,
                            onInstall = cb::onInstallBundledRuntime,
                            onRemove = cb::onRemoveBundledRuntime
                        )
                    }
                    if (!managerMode && !hasInstalledRuntime) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (!ready.value) uiStr(R.string.l_ob_wait_for_1_s_to_finish, bundledRuntimeName)
                            else uiStr(R.string.l_ob_install_at_least_one_wine_or),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ComponentList(
                    visible,
                    all.isEmpty(),
                    installing,
                    installingLabel,
                    installingProgress,
                    cb,
                    Modifier.weight(1.2f).fillMaxHeight()
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(uiStr(R.string.l_ob_choose_components), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (managerMode) uiStr(R.string.l_ob_install_and_manage_runtime_versions)
                        else uiStr(R.string.l_ob_install_as_many_versions_as_you),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    SourceSelector { cb.onBrowseLocal() }
                    if (showLocalInstallProgress) {
                        Spacer(Modifier.height(10.dp))
                        InstallProgressCard(installingLabel, installingProgress)
                    }
                    Spacer(Modifier.height(12.dp))
                    CategorySelector(category, categories) { category = it }
                    if (category == "GPU driver") {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { cb.onBrowseDriver() }) { Text(uiStr(R.string.l_ob_install_local_driver)) }
                    }
                    if (showBundled) {
                        Spacer(Modifier.height(10.dp))
                        CoreComponentCard(
                            ready = ready,
                            progress = progress,
                            installed = bundledInstalled.value,
                            inUse = bundledInUse.value,
                            busy = installing == bundledRuntimeId,
                            locked = installing != null,
                            onInstall = cb::onInstallBundledRuntime,
                            onRemove = cb::onRemoveBundledRuntime
                        )
                    }
                }
                if (all.isEmpty()) item { LoadingCard() }
                else items(visible, key = { it.id }) {
                    ComponentCard(
                        it,
                        installing == it.id,
                        installing != null,
                        installingLabel,
                        installingProgress,
                        cb
                    )
                }
                if (!managerMode && !hasInstalledRuntime) {
                    item {
                        Text(
                            if (!ready.value) uiStr(R.string.l_ob_continue_unlocks_when_1_s_finishes, bundledRuntimeName)
                            else uiStr(R.string.l_ob_install_at_least_one_wine_or),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        ComponentsFooter(
            back = onBack,
            next = onContinue,
            landscape = landscape,
            nextEnabled = managerMode || hasInstalledRuntime,
            nextLabel = if (managerMode) uiStr(R.string.l_ed_done) else uiStr(R.string.l_ob_continue)
        )
    }
}

@Composable
private fun ComponentList(
    list: List<OnboardingComponent>,
    loading: Boolean,
    installing: String?,
    installingLabel: String?,
    installingProgress: Int,
    cb: OnboardingCallbacks,
    modifier: Modifier
) {
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loading) item { LoadingCard() }
        else if (list.isEmpty()) item {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                Text(
                    uiStr(R.string.l_ob_no_components_available_in_this_category),
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else items(list, key = { it.id }) {
            ComponentCard(
                it,
                installing == it.id,
                installing != null,
                installingLabel,
                installingProgress,
                cb
            )
        }
    }
}

@Composable
private fun SourceSelector(local: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) {
        Row(Modifier.height(56.dp)) {
            SourcePart(Icons.Outlined.Dns, uiStr(R.string.l_ob_winlator_servers), true, {}, Modifier.weight(1f))
            SourcePart(Icons.Outlined.Folder, uiStr(R.string.l_ob_local_package), false, local, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SourcePart(icon: ImageVector, label: String, selected: Boolean, click: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = click,
        modifier = modifier.fillMaxHeight(),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CategorySelector(selected: String, categories: List<String>, select: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        categories.forEach { category ->
            CategoryTile(com.winlator.cmod.ui.L10nDict.t(category), selected == category) { select(category) }
        }
    }
}

@Composable
private fun CoreComponentCard(
    ready: State<Boolean>,
    progress: State<Int>,
    installed: Boolean,
    inUse: Boolean,
    busy: Boolean,
    locked: Boolean,
    onInstall: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) {
        Column(Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.InsertDriveFile, null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(bundledRuntimeName, fontWeight = FontWeight.SemiBold)
                    val status = when {
                        busy -> uiStr(R.string.l_ob_working)
                        installed && inUse -> uiStr(R.string.l_ob_bundled_installed_in_use)
                        installed -> uiStr(R.string.l_ob_bundled_installed)
                        !ready.value -> uiStr(R.string.l_ob_bundled_installing_1_s, progress.value)
                        else -> uiStr(R.string.l_ob_bundled_not_installed)
                    }
                    Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                when {
                    busy || (!ready.value && !installed) -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    installed -> OutlinedButton(onClick = onRemove, enabled = !locked && !inUse) {
                        Icon(Icons.Outlined.DeleteOutline, null)
                        Spacer(Modifier.width(5.dp))
                        Text(if (inUse) uiStr(R.string.l_ob_in_use) else uiStr(R.string.l_set_delete))
                    }
                    else -> OutlinedButton(onClick = onInstall, enabled = !locked) {
                        Icon(Icons.Outlined.Download, null)
                        Spacer(Modifier.width(5.dp))
                        Text(uiStr(R.string.l_ob_install))
                    }
                }
            }
            if (busy) DownloadProgress("cmp:$bundledRuntimeId", Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun ComponentCard(
    item: OnboardingComponent,
    busy: Boolean,
    locked: Boolean,
    installingLabel: String?,
    installingProgress: Int,
    cb: OnboardingCallbacks
) {
    Surface(
        Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.InsertDriveFile, null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val status = when {
                        busy && installingProgress >= 0 ->
                            "${installingLabel ?: uiStr(R.string.l_ob_installing)} • ${installingProgress}%"
                        busy -> installingLabel ?: uiStr(R.string.l_ob_working)
                        item.inUse -> uiStr(R.string.l_ob_1_s_in_use, componentTypeTitle(item.type))
                        else -> componentTypeTitle(item.type)
                    }
                    Text(
                        status,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                else if (item.installed && item.removable) {
                    OutlinedButton(onClick = { cb.onRemove(item.id) }, enabled = !locked && !item.inUse) {
                        Icon(Icons.Outlined.DeleteOutline, null)
                        Spacer(Modifier.width(5.dp))
                        Text(if (item.inUse) uiStr(R.string.l_ob_in_use) else uiStr(R.string.l_set_delete))
                    }
                } else if (!item.installed) {
                    OutlinedButton(onClick = { cb.onInstall(item.id) }, enabled = !locked) { Text(uiStr(R.string.l_lbl_download)) }
                } else Icon(Icons.Outlined.Check, null)
            }
            val trackKey = "cmp:" + item.id
            if (busy && com.winlator.cmod.core.DownloadTracker.states[trackKey] != null) {
                // Downloading: bar with pause / resume / cancel.
                Spacer(Modifier.height(9.dp))
                com.winlator.cmod.ui.components.DownloadProgress(trackKey)
            } else if (busy) {
                Spacer(Modifier.height(9.dp))
                if (installingProgress >= 0) {
                    LinearProgressIndicator(
                        progress = { installingProgress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun InstallProgressCard(label: String?, progress: Int) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .55f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.InsertDriveFile, null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(uiStr(R.string.l_ob_component_installation), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (progress >= 0) "${label ?: uiStr(R.string.l_ob_installing)} • ${progress}%"
                        else label ?: uiStr(R.string.l_ob_installing_component),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            }
            Spacer(Modifier.height(10.dp))
            if (progress >= 0) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LoadingCard() {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(12.dp))
            Text(uiStr(R.string.l_ob_loading_component_catalog))
        }
    }
}

@Composable
private fun ComponentsFooter(
    back: () -> Unit,
    next: () -> Unit,
    landscape: Boolean,
    nextEnabled: Boolean,
    nextLabel: String
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = if (landscape) 22.dp else 20.dp,
                vertical = if (landscape) 8.dp else 12.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = back,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = defaultActionShape
            ) { Text(uiStr(R.string.l_lib_back)) }
            Button(
                onClick = next,
                enabled = nextEnabled,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = defaultActionShape
            ) { Text(nextLabel) }
        }
    }
}
