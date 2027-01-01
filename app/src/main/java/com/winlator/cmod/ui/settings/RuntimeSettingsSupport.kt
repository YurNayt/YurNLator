package com.winlator.cmod.ui.settings

import com.winlator.cmod.core.Adreno850
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.L10nDict
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind
import com.winlator.cmod.ui.components.Glossary
import com.winlator.cmod.ui.components.GlossaryHelpIcon
import com.winlator.cmod.core.ProtonVersions
import com.winlator.cmod.core.VersionGroups
import com.winlator.cmod.contents.ContentCatalogs
import com.winlator.cmod.contents.ContentFileImport
import com.winlator.cmod.ui.components.ChoiceList
import com.winlator.cmod.ui.components.ChoiceOption
import com.winlator.cmod.ui.components.ChoiceRow
import com.winlator.cmod.ui.components.ChoiceSheet
import com.winlator.cmod.contents.DriverOrigins
import androidx.compose.material.icons.outlined.VolumeUp
import com.winlator.cmod.ui.components.GPU_DRIVER
import com.winlator.cmod.ui.components.WRAPPER
import com.winlator.cmod.ui.components.componentTypeIcon
import com.winlator.cmod.ui.components.PickerSheet
import com.winlator.cmod.ui.components.PickerSheetHeader
import com.winlator.cmod.ui.components.PickerOption
import com.winlator.cmod.ui.components.PickerAction
import com.winlator.cmod.core.DriverNames
import com.winlator.cmod.core.LocalInstalls
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.contents.ContentProfile
import com.winlator.cmod.core.Cross86Import
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.RemoteFetch
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.contents.PanVkTargets
import com.winlator.cmod.contents.AutoMaliDriver
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.contents.RemoteDriverCatalog
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.ProtonPackageManager
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineThemeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.CloudDownload
import kotlinx.coroutines.launch
import com.winlator.cmod.core.MaliCompat
import com.winlator.cmod.core.DownloadTracker

internal data class VersionCatalog(val all: List<String>, val installed: Set<String>)
internal data class DriverOption(
    val id: String,
    val label: String,
    val installed: Boolean,
    val remoteUrl: String? = null,
    /** Driver author for downloads (see DriverSources); null for installed drivers. */
    val author: String? = null,
    val sourceId: String? = null
)
internal data class WineRuntimeOption(
    val id: String,
    val label: String,
    val type: String,
    val version: String,
    val installed: Boolean
)
internal data class SettingsCatalog(
    val dxvk: VersionCatalog,
    val vkd3d: VersionCatalog,
    val fex: VersionCatalog,
    val box: VersionCatalog,
    val wow: VersionCatalog,
    val drivers: List<DriverOption>,
    val rendererDrivers: Map<String, String>
)

/**
 * Adds the downloadable component list to [manager].
 * allowNetwork=false uses only the saved list (instant, works offline); otherwise
 * RemoteFetch refreshes it at most every few minutes and falls back to the saved copy.
 */
private suspend fun syncRemoteContents(context: Context, manager: ContentsManager, allowNetwork: Boolean = true) {
    withContext(Dispatchers.IO) {
        runCatching {
            manager.syncContents()
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val url = prefs.getString("downloadable_contents_url", ContentsManager.REMOTE_PROFILES)
                ?: ContentsManager.REMOTE_PROFILES
            if (allowNetwork) ContentCatalogs.refresh(context)
            val body = if (allowNetwork) RemoteFetch.get(context, url) else RemoteFetch.cached(context, url)
            manager.setRemoteProfiles(body ?: "[]")
            manager.syncContents()
        }
    }
}

internal suspend fun loadWineRuntimeOptions(context: Context, allowNetwork: Boolean = true): List<WineRuntimeOption> = withContext(Dispatchers.IO) {
    val manager = ContentsManager(context)
    syncRemoteContents(context, manager, allowNetwork)
    val out = LinkedHashMap<String, WineRuntimeOption>()

    listOf(
        ContentProfile.ContentType.CONTENT_TYPE_WINE,
        ContentProfile.ContentType.CONTENT_TYPE_PROTON
    ).forEach { type ->
        manager.getProfiles(type).orEmpty().forEach { profile ->
            val id = ContentsManager.getEntryName(profile)
            out[id] = WineRuntimeOption(
                id = id,
                label = profile.catalogName ?: profile.verName,
                type = type.toString(),
                version = profile.verName,
                installed = profile.remoteUrl == null
            )
        }
    }

    ProtonPackageManager.getPackages(context).forEach { packageInfo ->
        val installed = ProtonPackageManager.isInstalled(context, packageInfo.identifier)
        val existing = out[packageInfo.identifier]
        if (existing?.installed != true) {
            out[packageInfo.identifier] = WineRuntimeOption(
                id = packageInfo.identifier,
                label = packageInfo.title,
                type = ContentProfile.ContentType.CONTENT_TYPE_PROTON.toString(),
                version = packageInfo.title,
                installed = installed
            )
        }
    }

    val mainId = WineInfo.MAIN_WINE_VERSION.identifier()

    out.values.sortedWith(
        compareByDescending<WineRuntimeOption> { it.id == WineInfo.MAIN_WINE_VERSION.identifier() }
            .thenByDescending { it.installed }
            .thenBy { it.type.lowercase() }
            .thenBy { it.label.lowercase() }
    )
}

internal suspend fun installWineRuntimeComponent(context: Context, option: WineRuntimeOption): String? {
    if (option.installed) return option.id
    val key = "wine:${option.id}"

    if (option.id == ProtonPackageManager.DEFAULT_IDENTIFIER) {
        return withContext(Dispatchers.IO) {
            DownloadTracker.beginComponent(context, key, option.label)
            DownloadTracker.installing(key)
            try {
                option.id.takeIf { ProtonPackageManager.installBundledPackage(context) }
            } finally {
                DownloadTracker.finish(key)
            }
        }
    }

    ProtonPackageManager.getPackage(option.id)?.let { packageInfo ->
        val archive = File(context.cacheDir, "winz-proton-${packageInfo.fileName}")
        val installed = withContext(Dispatchers.IO) {
            DownloadTracker.beginComponent(context, key, option.label)
            try {
                ProtonPackageManager.downloadPackage(packageInfo, archive, key) &&
                    run { DownloadTracker.installing(key); ProtonPackageManager.installPackage(context, packageInfo.identifier, archive) }
            } catch (_: DownloadTracker.CancelledException) {
                false
            } finally {
                archive.delete()
                DownloadTracker.finish(key)
            }
        }
        return packageInfo.identifier.takeIf {
            installed && ProtonPackageManager.isInstalled(context, packageInfo.identifier)
        }
    }

    val installedName = installRuntimeComponent(context, option.type, option.version, key) ?: return null
    val manager = ContentsManager(context)
    manager.syncContents()
    val type = ContentProfile.ContentType.getTypeByName(option.type) ?: return null
    return manager.getInstalledProfiles(type)
        .filter { it.verName == installedName }
        .maxByOrNull { it.verCode }
        ?.let { ContentsManager.getEntryName(it) }
}

internal suspend fun loadSettingsCatalog(
    context: Context,
    arm64: Boolean,
    selectedDxvk: String = "",
    selectedVkd3d: String = "",
    selectedFex: String = "",
    selectedBox: String = "",
    selectedDriver: String = "",
    allowNetwork: Boolean = true
): SettingsCatalog = withContext(Dispatchers.IO) {
    val manager = ContentsManager(context)
    syncRemoteContents(context, manager, allowNetwork)

    fun versions(
        type: ContentProfile.ContentType,
        bundled: Iterable<String>,
        selected: String,
        filterArm: Boolean = true
    ): VersionCatalog {
        val allowed: (String) -> Boolean = { value ->
            !filterArm || arm64 || !value.contains("arm64ec", ignoreCase = true)
        }
        val all = linkedSetOf<String>()
        bundled.filter { it.isNotBlank() && allowed(it) }.forEach(all::add)
        runCatching { manager.getProfiles(type) }.getOrNull().orEmpty()
            .map { it.verName }.filter(allowed).forEach(all::add)
        if (selected.isNotBlank()) all.add(selected)

        val installed = linkedSetOf<String>()
        bundled.filter { it.isNotBlank() && allowed(it) }.forEach(installed::add)
        runCatching { manager.getInstalledProfiles(type) }.getOrNull().orEmpty()
            .map { it.verName }.filter(allowed).forEach(installed::add)
        return VersionCatalog(all.toList(), installed)
    }

    val adreno = AdrenotoolsManager(context)
    val gpu = GpuProfileManager.detect(context)
    val rendererDrivers = linkedMapOf("system" to "System")
    val driverOptions = linkedMapOf<String, DriverOption>()
    if (GpuProfileManager.isAdreno850(context)) {
        val dd = DriverSources.BUILT_IN.first { it.id == Adreno850.SOURCE }
        rendererDrivers[Adreno850.DRIVER] = Adreno850.LABEL
        driverOptions[Adreno850.DRIVER] = DriverOption(Adreno850.DRIVER, Adreno850.LABEL,
            true, author = dd.name, sourceId = dd.id)
    }
    if (AutoMaliDriver.supported(context)) {
        val id = AutoMaliDriver.ID
        val arch = PanVkTargets.models[PanVkTargets.model(gpu.renderer)]
        val label = context.getString(R.string.l_gpu_driver_auto_mali) + (arch?.let { " · PanVK v$it" } ?: "")
        driverOptions[id] = DriverOption(id, label, true)
        if (PanVkTargets.model(gpu.renderer) in PanVkTargets.fauxModels) {
            val faux = DriverSources.BUILT_IN.first { it.id == PanVkTargets.FAUX_SOURCE }
            driverOptions[PanVkTargets.FAUX_ID] = DriverOption(PanVkTargets.FAUX_ID,
                "PanVK Faux123 universal v2.0.0", true, author = faux.name, sourceId = faux.id)
        }
    }

    context.resources.getStringArray(R.array.wrapper_graphics_driver_version_entries).forEach { version ->
        if (version.equals("System", ignoreCase = true) || GPUInformation.isDriverSupported(version, context)) {
            driverOptions[version.lowercase()] = DriverOption(version, version, true)
        }
    }
    val installedDrivers = runCatching { adreno.enumarateInstalledDrivers() }.getOrNull().orEmpty()
    val remoteDrivers = runCatching { RemoteDriverCatalog.load(context, allowNetwork) }.getOrNull().orEmpty()
    // Downloaded drivers keep their author, catalog name and place in the author's list.
    val originIds = remoteDrivers.mapNotNull { DriverOrigins.installedIdFor(context, it.url, installedDrivers)?.lowercase() }.toSet()
    installedDrivers.forEach { id ->
        if (id.lowercase() in originIds) return@forEach
        val label = listOf(adreno.getDriverName(id), adreno.getDriverVersion(id))
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { id }
        if (GPUInformation.isAdrenoGPU(context)) rendererDrivers[id] = label // compositor: system only elsewhere
        driverOptions[id.lowercase()] = DriverOption(id, label, true)
    }
    remoteDrivers.forEach { remote ->
        val installedId = DriverOrigins.installedIdFor(context, remote.url, installedDrivers)
        if (installedId != null) {
            if (installedId.lowercase() !in driverOptions) {
                if (GPUInformation.isAdrenoGPU(context)) rendererDrivers[installedId] = remote.name
                driverOptions[installedId.lowercase()] = DriverOption(installedId, remote.name, true, author = remote.repository, sourceId = remote.sourceId)
            }
            return@forEach
        }
        if (Adreno850.DRIVER in driverOptions && remote.sourceId == Adreno850.SOURCE &&
            remote.url.substringAfterLast('/') == Adreno850.ASSET) return@forEach
        if (PanVkTargets.FAUX_ID in driverOptions && remote.sourceId == PanVkTargets.FAUX_SOURCE &&
            remote.url.substringAfterLast('/') == PanVkTargets.FAUX_ASSET) return@forEach
        driverOptions[remote.id] =
            DriverOption(remote.name, remote.name, false, remote.url, remote.repository, remote.sourceId)
    }
    if (selectedDriver.isNotBlank() && driverOptions.values.none { it.installed && it.id.equals(selectedDriver, ignoreCase = true) }) {
        driverOptions["selected:${selectedDriver.lowercase()}"] = DriverOption(selectedDriver, selectedDriver, true)
    }

    SettingsCatalog(
        dxvk = versions(
            ContentProfile.ContentType.CONTENT_TYPE_DXVK,
            context.resources.getStringArray(R.array.dxvk_version_entries).toList(),
            selectedDxvk
        ),
        vkd3d = versions(
            ContentProfile.ContentType.CONTENT_TYPE_VKD3D,
            context.resources.getStringArray(R.array.vkd3d_version_entries).toList(),
            selectedVkd3d
        ),
        fex = versions(
            ContentProfile.ContentType.CONTENT_TYPE_FEXCORE,
            listOf(DefaultVersion.FEXCORE), selectedFex, false
        ),
        box = versions(
            ContentProfile.ContentType.CONTENT_TYPE_BOX64,
            listOf(DefaultVersion.BOX64), selectedBox, false
        ),
        wow = versions(
            ContentProfile.ContentType.CONTENT_TYPE_WOWBOX64,
            listOf(DefaultVersion.WOWBOX64), selectedBox, false
        ),
        drivers = if (gpu.recommendedProfile == com.winlator.cmod.core.GpuProfile.MALI)
            driverOptions.values.sortedBy { PanVkTargets.warningTarget(gpu.renderer, it.label, it.sourceId) != null }
        else driverOptions.values.toList(),
        rendererDrivers = rendererDrivers
    )
}

internal suspend fun installRuntimeComponent(
    context: Context,
    typeName: String,
    version: String,
    key: String = "$typeName:$version"
): String? {
    DownloadTracker.beginComponent(context, key, "$typeName $version")
    try {
        return installRuntimeComponentTracked(context, typeName, version, key)
    } finally {
        DownloadTracker.finish(key)
    }
}

private suspend fun installRuntimeComponentTracked(
    context: Context,
    typeName: String,
    version: String,
    key: String
): String? {
    val manager = ContentsManager(context)
    val profile = withContext(Dispatchers.IO) {
        try {
            syncRemoteContents(context, manager)
            val type = ContentProfile.ContentType.getTypeByName(typeName) ?: return@withContext null
            manager.getProfiles(type).orEmpty().firstOrNull {
                it.verName == version && it.remoteUrl != null
            }
        } catch (_: Exception) {
            null
        }
    } ?: return null

    // Same file name for the same package: a paused / interrupted download continues.
    val archive = File(context.cacheDir, "winz-" + Integer.toHexString(profile.remoteUrl.hashCode()))
    val downloaded = withContext(Dispatchers.IO) {
        try {
            DownloadTracker.download(key, profile.remoteUrl, archive, true)
        } catch (_: Exception) {
            archive.delete()
            false
        }
    }
    if (!downloaded) return null
    DownloadTracker.installing(key)

    val result = suspendCoroutine<String?> { continuation ->
        manager.extraContentFile(Uri.fromFile(archive), object : ContentsManager.OnInstallFinishedCallback {
            override fun onFailed(reason: ContentsManager.InstallFailedReason, error: Exception?) {
                continuation.resume(null)
            }

            override fun onSucceed(extracted: ContentProfile) {
                if (!ContentsManager.acceptPackage(context, extracted, profile)) {
                    continuation.resume(null)
                    return
                }
                // A Wine / Proton package takes the catalog's name (GE-Proton vs Proton of one version).
                ContentsManager.adoptCatalogName(context, extracted, profile.verName, profile.verCode)
                manager.finishInstallContent(extracted, object : ContentsManager.OnInstallFinishedCallback {
                    override fun onFailed(reason: ContentsManager.InstallFailedReason, error: Exception?) {
                        continuation.resume(
                            if (reason == ContentsManager.InstallFailedReason.ERROR_EXIST) extracted.verName else null
                        )
                    }

                    override fun onSucceed(installed: ContentProfile) {
                        continuation.resume(installed.verName)
                    }
                })
            }
        })
    }
    archive.delete()
    ContentsManager.cleanTmpDir(context)
    manager.syncContents()
    return result
}

internal suspend fun installAdrenoDriver(context: Context, option: DriverOption): String? =
    withContext(Dispatchers.IO) {
        if (option.remoteUrl != null) {
            RemoteDriverCatalog.install(context, option.remoteUrl, "driver:${option.remoteUrl}", option.label).takeIf { it.isNotBlank() }
        } else {
            option.id.takeIf { option.installed }
        }
    }

internal fun readConfig(config: String?, key: String, separator: Char): String {
    config.orEmpty().split(separator).forEach { token ->
        val index = token.indexOf('=')
        if (index > 0 && token.substring(0, index).trim() == key) {
            return token.substring(index + 1).trim()
        }
    }
    return ""
}

internal fun writeConfig(config: String?, key: String, value: String, separator: Char): String {
    val out = ArrayList<String>()
    var found = false
    config.orEmpty().split(separator).filter { it.isNotBlank() }.forEach { token ->
        val index = token.indexOf('=')
        if (index > 0 && token.substring(0, index).trim() == key) {
            out += "$key=$value"
            found = true
        } else {
            out += token.trim()
        }
    }
    if (!found) out += "$key=$value"
    return out.joinToString(separator.toString())
}

internal fun normalizeResolution(value: String): String =
    value.replace(Regex("\\s*\\(.*\\)$"), "").trim()

private fun settingDisplayLabel(value: String): String =
    L10nDict.t(if (value == "Lanczos 2 (16-tap)") "Lanczos 2" else value)

internal fun settingFieldLabel(label: String): String = L10nDict.t(when (label) {
    "Graphics Driver" -> "OpenGL Driver"
    "Driver Version" -> "Vulkan Driver"
    else -> label
})

internal fun settingPickerHeader(label: String): (@Composable () -> Unit)? {
    val (icon, subtitle) = when (label) {
        "Graphics Driver", "OpenGL Driver" -> componentTypeIcon(GPU_DRIVER) to R.string.l_hint_freedreno
        "Driver Version", "Vulkan Driver" -> componentTypeIcon(GPU_DRIVER) to R.string.l_rt_installed_drivers_or_get_a_new
        "Audio Driver" -> Icons.Outlined.VolumeUp to R.string.l_rt_audio_driver_subtitle
        "Renderer Driver" -> componentTypeIcon(GPU_DRIVER) to R.string.l_rt_renderer_driver_subtitle
        "DX Wrapper" -> componentTypeIcon(WRAPPER) to R.string.l_rt_dx_wrapper_subtitle
        "DDraw Wrapper" -> componentTypeIcon(WRAPPER) to R.string.l_rt_ddraw_wrapper_subtitle
        "DXVK Version" -> componentTypeIcon("DXVK") to R.string.l_rt_dxvk_subtitle
        "VKD3D Version" -> componentTypeIcon("VKD3D") to R.string.l_rt_vkd3d_subtitle
        "FEXCore Version" -> componentTypeIcon("FEXCore") to R.string.l_rt_emulator_versions_subtitle
        "Box64 Version" -> componentTypeIcon("Box64") to R.string.l_rt_emulator_versions_subtitle
        "WOWBox64 Version" -> componentTypeIcon("WOWBox64") to R.string.l_rt_emulator_versions_subtitle
        else -> return null
    }
    return { PickerSheetHeader(settingFieldLabel(label), uiStr(subtitle), icon) }
}

private fun settingChoiceEntries(label: String, entries: List<String>): List<String> =
    if (label == "Graphics Driver") listOf("Zink", "Freedreno") else entries
private fun settingChoiceSelected(label: String, selected: String): String =
    if (label == "Graphics Driver" && selected.equals("wrapper", ignoreCase = true)) "Zink" else selected

@Composable
internal fun SettingsCard(border: BorderStroke? = null, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(border ?: BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .72f)))
    ) {
        Column { content() }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .52f)
    )
}

@Composable
private fun WallpaperPreview() {
    val context = LocalContext.current
    val file = WineThemeManager.getUserWallpaperFile(context)
    val stamp = if (file.isFile) file.lastModified() else 0L
    val bitmap = remember(stamp) {
        if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Wallpaper preview",
                modifier = Modifier.fillMaxWidth().height(132.dp).clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop
            )
        } else {
            Image(
                painter = painterResource(R.drawable.wallpaper),
                contentDescription = "Wallpaper preview",
                modifier = Modifier.fillMaxWidth().height(132.dp).clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun StackedSelection(label: String, value: String) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SettingChoiceRow(
    label: String,
    selected: String,
    supportingText: String? = null,
    showHelp: Boolean = true,
    summary: String? = null,
    stacked: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                val value = summary ?: choiceLabel(label, selected, settingDisplayLabel(selected))
                val badge = label == "Rendering Mode" || label == "Startup Selection" || label == "Renderer Driver" ||
                    selected == "Builtin (Wine)" || selected == "Native (Windows)"
                val title = settingFieldLabel(label)
                if (stacked) StackedSelection(title, value)
                else SettingSelection(if (label == "BCn layer (Winlator Mali)") title.substringBefore(" (") else title,
                    value, forceBadge = badge,
                    plain = label == "Texture Filter" || label == "GPU Name")
                SettingHint(SettingHints.of(label))
                if (supportingText != null) {
                    Text(
                        supportingText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (showHelp) GlossaryHelpIcon(label)
        }
    }
}

@Composable
internal fun SettingChoice(
    label: String,
    selected: String,
    entries: List<String>,
    supportingText: String? = null,
    inline: Boolean? = null,
    inlineOptionBorder: BorderStroke? = null,
    showHelp: Boolean = true,
    summary: String? = null,
    stacked: Boolean = false,
    onSelected: (String) -> Unit
) {
    val displayLabel = settingFieldLabel(label)
    val displaySelected = settingChoiceSelected(label, selected)
    val displayEntries = settingChoiceEntries(label, entries).distinct()
    val expandsInline = inline ?: (displayEntries.size in 1..4)
    var expanded by remember(label, expandsInline) { mutableStateOf(false) }
    val options = displayEntries.map { ChoiceOption(it, settingDisplayLabel(it)) }
    Column(Modifier.fillMaxWidth()) {
        SettingChoiceRow(label, displaySelected, supportingText, showHelp = showHelp, summary = summary, stacked = stacked) {
            expanded = !expandsInline || !expanded
        }
        if (expandsInline) {
            InlineChoiceOptions(expanded, options, displaySelected, inlineOptionBorder) {
                if (expanded) {
                    expanded = false
                    onSelected(it.value)
                }
            }
        } else if (expanded) {
            ChoiceSheet(
                title = displayLabel,
                options = options,
                selected = displaySelected,
                onPick = { onSelected(it.value) },
                onDismiss = { expanded = false },
                header = settingPickerHeader(label)
            )
        }
        if (label == "Desktop Background" && selected.equals("Image", ignoreCase = true)) {
            WallpaperPreview()
        }
    }
}

@Composable
internal fun ExpandSettings(expanded: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(Motion.tween(MotionKind.VAR_LIST), expandFrom = Alignment.Top) +
            fadeIn(Motion.tween(MotionKind.VAR_LIST)),
        exit = shrinkVertically(Motion.tween(MotionKind.VAR_LIST), shrinkTowards = Alignment.Top) +
            fadeOut(Motion.tween(MotionKind.VAR_LIST))
    ) {
        Column { content() }
    }
}

@Composable
internal fun InlineChoiceOptions(
    expanded: Boolean,
    options: List<ChoiceOption>,
    selected: String,
    border: BorderStroke? = null,
    onPick: (ChoiceOption) -> Unit
) {
    ExpandSettings(expanded) {
        if (options.size <= 4) {
            Column(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (option in options) {
                    ChoiceRow(option = option, selected = selected, onClick = { onPick(option) }, compact = true, border = border)
                }
            }
        } else {
            ChoiceList(
                options = options,
                selected = selected,
                onPick = onPick,
                modifier = Modifier.heightIn(max = 220.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                compactOptions = true,
                optionBorder = border
            )
        }
    }
}

@Composable
internal fun SettingMappedChoice(
    label: String,
    selectedId: String,
    entries: Map<String, String>,
    inline: Boolean? = null,
    inlineOptionBorder: BorderStroke? = null,
    summary: String? = null,
    stacked: Boolean = false,
    onSelectedId: (String) -> Unit
) {
    val shown = entries[selectedId] ?: selectedId
    SettingChoice(label, shown, entries.values.toList(), inline = inline, inlineOptionBorder = inlineOptionBorder,
        summary = summary, stacked = stacked) { selectedLabel ->
        onSelectedId(entries.entries.firstOrNull { it.value == selectedLabel }?.key ?: selectedId)
    }
}

internal fun DriverOption.selectionLabel(): String =
    if (id == AutoMaliDriver.ID) "Mesa ${AutoMaliDriver.VERSION}-devel" else DriverNames.selection(label, sourceId)

@Composable
internal fun RendererDriverChoice(saved: String, vulkan: String, follow: Boolean, catalog: SettingsCatalog,
                                 onSelected: (String, Boolean) -> Unit) {
    val automatic = catalog.rendererDrivers.keys.firstOrNull { it.equals(vulkan, true) } ?: "system"
    val selected = if (follow) automatic else saved
    val autoLabel = if (LocalConfiguration.current.locales[0].language == "ru") "Авто" else "Auto"
    val option = catalog.drivers.firstOrNull { it.id.equals(selected, true) }
    val summary = if (selected.equals("system", true)) null else
        (option?.selectionLabel() ?: DriverNames.selection(catalog.rendererDrivers[selected] ?: selected))
            .substringBefore(" (").trimEnd()
    val choices = linkedMapOf("" to autoLabel) + catalog.rendererDrivers
    SettingMappedChoice("Renderer Driver", if (follow) "" else selected, choices,
        summary = if (follow) "$autoLabel · ${summary ?: catalog.rendererDrivers[selected]}" else summary) { id ->
        onSelected(id.ifEmpty { automatic }, id.isEmpty() || id.equals(vulkan, true))
    }
}

internal fun arm64TranslatorChoiceId(emulator: String, wineVersion: String): String {
    val effective = Cross86Runtime.effectiveEmulator(emulator, wineVersion)
    return when {
        Cross86Runtime.selected(effective) -> Cross86Runtime.selection(Cross86Runtime.revision(effective))
        effective.equals("FEXCore", ignoreCase = true) -> "FEXCore"
        else -> "WOWBox64"
    }
}

@Composable
internal fun SettingArm64Translator(wineVersion: String, emulator: String, onSelected: (String) -> Unit) {
    val supported = Cross86Runtime.supported(wineVersion)
    val entries = linkedMapOf("FEXCore" to "FEXCore", "WOWBox64" to "WOWBox64")
    if (supported) entries[Cross86Runtime.EMULATOR] = uiStr(R.string.l_cross86_translator)
    val label = if (supported) uiStr(R.string.l_cpu_translator) else "32-bit Emulator"
    val effective = arm64TranslatorChoiceId(emulator, wineVersion)
    val revision = Cross86Runtime.revision(effective)
    val translator = if (revision != null) Cross86Runtime.EMULATOR else effective
    var lastRevision by remember(wineVersion) { mutableStateOf(revision ?: Cross86Runtime.REVISIONS.last()) }
    SettingMappedChoice(label, translator, entries,
        summary = Cross86Runtime.EMULATOR.takeIf { revision != null }) { id ->
        if (revision != null) lastRevision = revision
        onSelected(if (id == Cross86Runtime.EMULATOR) Cross86Runtime.selection(lastRevision) else id)
    }
    if (revision != null) {
        SettingsDivider()
        Cross86VersionSetting(revision) {
            onSelected(Cross86Runtime.selection(it))
        }
    }
}

@Composable
internal fun SettingWineRuntimeChoice(
    label: String,
    selectedId: String,
    options: List<WineRuntimeOption>,
    installing: Set<String>,
    onInstall: (WineRuntimeOption) -> Unit,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedOption = options.firstOrNull { it.id == selectedId }
    val filterForMali = MaliCompat.active(LocalContext.current)
    // Prepare both tabs once. Toggling the family or starting a download only changes the rows shown.
    val catalog by produceState<RuntimePickerCatalog?>(null, options, selectedId, filterForMali) {
        value = withContext(Dispatchers.Default) {
            prepareRuntimePicker(options, selectedId, filterForMali)
        }
    }
    val update = catalog?.takeIf { it.selectedId == selectedId }?.update
        ?.let { candidate -> options.firstOrNull { it.id == candidate.id } }
    var runtimeFamily by remember(selectedOption?.type) {
        mutableStateOf(if (selectedOption?.type.equals("Wine", true)) "Wine" else "Proton")
    }
    Box(Modifier.fillMaxWidth()) {
        Surface(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Color.Transparent) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val value = selectedOption?.label ?: selectedId.ifBlank { uiStr(R.string.l_rt_choose_a_version) }
                            StackedSelection(L10nDict.t(label), value)
                        }
                        GlossaryHelpIcon(label)
                    }
                    if (update != null) {
                        val updateText = uiStr(R.string.l_rt_update_available_1_s, update.label)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                updateText, Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = { if (update.installed) onSelected(update.id) else onInstall(update) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Outlined.CloudDownload, updateText, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
    val ready = catalog
    if (expanded && ready != null) {
        val choices = remember(ready, runtimeFamily, installing, LocalConfiguration.current) {
            ready.groups[runtimeFamily].orEmpty().flatMap { (family, members) ->
                members.map { o ->
                    ChoiceOption(
                        o.id, o.label,
                        if (o.id == ready.update?.id) uiStr(R.string.l_upd_notice_text) else null,
                        installed = o.installed, busy = "wine:${o.id}" in installing,
                        group = family, downloadKey = "wine:${o.id}", expandGroupOnClick = true,
                        section = runtimeGroup(o).substringBefore(" · ")
                    )
                }
            }
        }
        ChoiceSheet(
            title = L10nDict.t(label),
            fillAvailableHeight = true,
            header = {
                Column {
                    Text(L10nDict.t(label), modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        listOf("Proton", "Wine").forEachIndexed { index, family ->
                            SegmentedButton(
                                selected = runtimeFamily == family,
                                onClick = { runtimeFamily = family },
                                shape = SegmentedButtonDefaults.itemShape(index, 2, MaterialTheme.shapes.medium),
                                label = { Text(family) }
                            )
                        }
                    }
                }
            },
            options = choices,
            selected = selectedId,
            onPick = { picked ->
                options.firstOrNull { it.id == picked.value }?.let { o ->
                    if (o.installed) onSelected(o.id) else onInstall(o)
                }
            },
            onDismiss = { expanded = false }
        )
    }
}

private data class RuntimePickerCatalog(
    val selectedId: String,
    val update: WineRuntimeOption?,
    val groups: Map<String, List<Pair<String, List<WineRuntimeOption>>>>
)

private fun prepareRuntimePicker(
    options: List<WineRuntimeOption>, selectedId: String, filterForMali: Boolean
): RuntimePickerCatalog {
    val current = options.firstOrNull { it.id == selectedId }
    val update = current?.let { ProtonVersions.newerThan(it.label, options.map { option -> option.label }) }
        ?.let { newer -> options.firstOrNull { it.label == newer } }
    val fitting = options.filter { !filterForMali || it.id == selectedId || MaliCompat.fits(it.type, it.label) }
    val groups = listOf("Proton", "Wine").associateWith { family ->
        val members = fitting.filter { it.type.equals(family, true) }
        val group = members.associateWith(::runtimeGroup)
        val sorted = members.sortedWith(
            compareBy<WineRuntimeOption> { group.getValue(it).first().digitToIntOrNull() ?: 4 }
                .thenBy { if ("arm64ec" in (it.id + it.label).lowercase()) 0 else if ("x86" in (it.id + it.label).lowercase()) 1 else 2 }
                .thenBy { it.label.lowercase() }
        )
        VersionGroups.arrange(sorted, group::getValue, ::runtimeGroupingLabel) { it.installed }
    }
    return RuntimePickerCatalog(selectedId, update, groups)
}

private val ddRuntime = Regex("""\bdd\b""")
private val legacyRuntime = Regex("""\s*\(Legacy\)$""", RegexOption.IGNORE_CASE)

private fun runtimeGroup(option: WineRuntimeOption): String {
    val name = (option.id + " " + option.label).lowercase().replace('_', '-')
    val flavor = when {
        "droiddeck" in name || ddRuntime.containsMatchIn(name) -> "1 DD Proton"
        "ge-proton" in name -> "2 GE Proton"
        "cachyos" in name -> "3 CachyOS Proton"
        "proton" in name -> "0 Valve Proton"
        else -> "Wine"
    }
    val architecture = when {
        "arm64ec" in name -> "arm64ec"
        "x86-64" in name -> "x86_64"
        else -> "other"
    }
    return "$flavor · $architecture"
}

private fun runtimeGroupingLabel(option: WineRuntimeOption): String =
    option.label.replace(legacyRuntime, "")

@Composable
internal fun rememberRuntimeFileImporter(
    prefix: String,
    onSelected: (String) -> Unit
): Pair<Boolean, () -> Unit> {
    var importing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    if (prefix == Cross86Runtime.EMULATOR) return rememberCross86Importer(onSelected)
    val onImported by rememberUpdatedState(onSelected)
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            try {
                when (val result = ContentFileImport.import(context, uri)) {
                    is ContentFileImport.Result.Failed -> Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                    is ContentFileImport.Result.Ok -> {
                        if (result.type.equals(prefix, ignoreCase = true)) {
                            onImported(result.versionName)
                            Toast.makeText(context, uiStr(R.string.l_rt_installed_1_s_2, result.versionName), Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, uiStr(R.string.l_rt_installed_1_s_it_s_a, result.versionName, result.type), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } finally {
                importing = false
            }
        }
    }
    return importing to { importLauncher.launch(arrayOf("*/*")) }
}

private fun fullTranslatorVersion(context: Context, prefix: String, value: String): Boolean = when (prefix) {
    Cross86Runtime.EMULATOR -> !Cross86Import.local(value)
    "FEXCore", "Box64", "WOWBox64" -> !LocalInstalls.contains(context, LocalInstalls.key(prefix, value))
    else -> false
}

@Composable
internal fun RuntimeVersionSelection(label: String, value: String, prefix: String) {
    val context = LocalContext.current
    val full = remember(context, prefix, value, LocalInstalls.revision.intValue) {
        value.isNotBlank() && fullTranslatorVersion(context, prefix, value)
    }
    val caption = when {
        value.isBlank() -> uiStr(R.string.l_rt_choose_a_version)
        full -> value
        else -> VersionGroups.selectionTitle(value, prefix)
    }
    SettingSelection(label, caption, forceBadge = full)
}

@Composable
internal fun SettingInstallChoice(
    label: String,
    selected: String,
    catalog: VersionCatalog,
    installing: Set<String>,
    prefix: String,
    onInstall: (String) -> Unit,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val (importing, importFile) = rememberRuntimeFileImporter(prefix) {
        onSelected(it)
        expanded = false
    }
    Box(Modifier.fillMaxWidth()) {
        Surface(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    RuntimeVersionSelection(L10nDict.t(label), selected, prefix)
                }
                GlossaryHelpIcon(label)
            }
        }
    }
    if (expanded) {
        RuntimeVersionSheet(
            label, selected, catalog, installing, prefix, onInstall, onSelected,
            onDismiss = { expanded = false },
            actions = listOf(
                PickerAction(Icons.Outlined.FileOpen, uiStr(R.string.l_wrp_install_from_file),
                    if (prefix == Cross86Runtime.EMULATOR) uiStr(R.string.cross86_import_hint)
                    else uiStr(R.string.l_rt_1_s_package_wcp_from_your, prefix), busy = importing, onClick = importFile)
            )
        )
    }
}

@Composable
internal fun RuntimeVersionSheet(
    label: String,
    selected: String,
    catalog: VersionCatalog,
    installing: Set<String>,
    prefix: String,
    onInstall: (String) -> Unit,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    actions: List<PickerAction> = emptyList()
) {
    ChoiceSheet(
        title = L10nDict.t(label),
        options = runtimeVersionOptions(LocalContext.current, selected, catalog, installing, prefix),
        selected = selected,
        onPick = { if (it.installed) onSelected(it.value) else onInstall(it.value) },
        onDismiss = onDismiss,
        header = settingPickerHeader(label),
        compactOptions = true,
        actions = actions
    )
}

internal fun runtimeVersionOptions(
    context: Context,
    selected: String,
    catalog: VersionCatalog,
    installing: Set<String>,
    prefix: String
): List<ChoiceOption> {
    val fitting = compatibleRuntimeVersions(context, prefix, selected, catalog.all)
    fun isInstalled(value: String) =
        value == selected || catalog.installed.any { it.equals(value, ignoreCase = true) }

    return VersionGroups.arrange(fitting, { prefix }, { it }, ::isInstalled).flatMap { (family, members) ->
        members.map { value ->
            val key = "$prefix:$value"
            ChoiceOption(
                value, if (fullTranslatorVersion(context, prefix, value)) value else VersionGroups.title(value, prefix),
                VersionGroups.note(value),
                installed = isInstalled(value), busy = key in installing, group = family, downloadKey = key
            )
        }
    }
}

private fun compatibleRuntimeVersions(
    context: Context,
    prefix: String,
    selected: String,
    versions: List<String>
): List<String> {
    if (!MaliCompat.active(context)) return versions
    return versions.filter { it == selected || MaliCompat.fits(context, prefix, it) }
}

@Composable
internal fun SettingDriverChoice(
    label: String,
    selected: String,
    options: List<DriverOption>,
    installing: Set<String>,
    onInstall: (DriverOption) -> Unit,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    val choose = rememberPanVkChoice()
    fun checkedInstall(option: DriverOption) {
        choose(option.label + " " + option.remoteUrl.orEmpty().substringAfterLast('/'), option.sourceId) { onInstall(option) }
    }
    if (showDownloads) DriverDownloadsDialog(options, installing, ::checkedInstall, onDismiss = { showDownloads = false },
        selected = selected, onSelected = onSelected)
    val context = LocalContext.current
    val importScope = rememberCoroutineScope()
    val selectedOption = options.firstOrNull { it.id.equals(selected, ignoreCase = true) }
    // Offline install: pick a driver archive from storage (Turnip / adrenotools format).
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        importScope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { AdrenotoolsManager(context).installDriver(uri) }.getOrDefault("")
            }
            importing = false
            if (id.isBlank()) {
                Toast.makeText(context, uiStr(R.string.l_rt_not_a_driver_archive_zip_with), Toast.LENGTH_LONG).show()
            } else {
                LocalInstalls.mark(context, "AdrenoTools", id)
                Toast.makeText(context, uiStr(R.string.l_rt_installed_1_s, id), Toast.LENGTH_SHORT).show()
                // Installed option: the caller selects it and reloads the list, no network involved.
                checkedInstall(DriverOption(id, id, true))
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Surface(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    val caption = selectedOption?.selectionLabel() ?: DriverNames.selection(selected)
                    SettingSelection(settingFieldLabel(label), caption, forceBadge = true)
                    SettingHint(SettingHints.of(label))
                }
                GlossaryHelpIcon(label)
            }
        }
    }
    if (expanded) {
        val filterForMali = MaliCompat.active(context)
        val maliAuthors = remember { DriverSources.BUILT_IN.filter { it.gpu == "mali" }.map { it.id }.toSet() }
        PickerSheet(
            title = uiStr(R.string.l_rt_gpu_driver),
            subtitle = uiStr(R.string.l_rt_installed_drivers_or_get_a_new),
            icon = componentTypeIcon(GPU_DRIVER),
            actions = listOf(
                PickerAction(Icons.Outlined.FileOpen, uiStr(R.string.l_wrp_install_from_file), uiStr(R.string.l_rt_driver_zip_from_your_storage_works), busy = importing) {
                    expanded = false
                    importLauncher.launch(arrayOf("*/*"))
                },
                PickerAction(Icons.Outlined.CloudDownload, uiStr(R.string.l_rt_download_drivers), uiStr(R.string.l_rt_pick_an_author_then_a_driver)) {
                    expanded = false
                    showDownloads = true
                }
            ),
            options = options.filter { it.installed }
                .filter {
                    !filterForMali || it.id.equals(selected, ignoreCase = true) || it.sourceId in maliAuthors ||
                        MaliCompat.fits(context, GPU_DRIVER, it.id) || MaliCompat.fits(context, GPU_DRIVER, it.label)
                }
                .map { o ->
                    val parsed = DriverNames.parse(o.label)
                    PickerOption(o.id, parsed.title, parsed.tags.joinToString(" · ").ifBlank { null })
                },
            selectedId = selected,
            onSelect = { id ->
                expanded = false
                val option = options.firstOrNull { it.id == id }
                choose("$id ${option?.label.orEmpty()}", option?.sourceId) { onSelected(id) }
            },
            onDismiss = { expanded = false }
        )
    }
}

@Composable
internal fun SettingToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChanged: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            val hint = SettingHints.of(label)
            Text(
                L10nDict.t(label),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (hint == null) FontWeight.Bold else null
            )
            SettingHint(hint)
        }
        GlossaryHelpIcon(label)
        Switch(checked = checked, onCheckedChange = onChanged, enabled = enabled)
    }
}

@Composable
internal fun SettingText(
    label: String,
    value: String,
    minLines: Int = 1,
    onChanged: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChanged,
        label = { Text(L10nDict.t(label)) },
        trailingIcon = if (Glossary.forLabel(label) != null) ({ GlossaryHelpIcon(label) }) else null,
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        minLines = minLines,
        maxLines = if (minLines > 1) 5 else 1,
        shape = MaterialTheme.shapes.medium
    )
}
