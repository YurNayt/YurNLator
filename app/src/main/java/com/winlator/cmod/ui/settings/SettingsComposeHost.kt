package com.winlator.cmod.ui.settings

import androidx.fragment.compose.AndroidFragment
import com.winlator.cmod.InputControlsFragment
import com.winlator.cmod.ui.isLandscapeTablet
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.winlator.cmod.ui.components.TabHeading
import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.AppWindowMode
import androidx.compose.material.icons.outlined.Download
import android.content.Context
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.BorderStroke
import com.winlator.cmod.ui.gpu.GpuProfilePreferenceCard
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storage
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.ThemedTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import com.winlator.cmod.ui.components.SettingsPageHeading
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.core.AppUpdater
import com.winlator.cmod.core.Cross86Presets
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.midi.MidiManager
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.session.SessionLogs
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.WinlatorThemePreferenceCard
import com.winlator.cmod.ui.theme.WinlatorThemeDesignerCard
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import kotlin.math.roundToInt

@Immutable
data class SettingChoice(val id: String, val name: String)

@Immutable
data class SettingsModel(
    val box64Presets: List<SettingChoice>,
    val selectedBox64Preset: String,
    val fexPresets: List<SettingChoice>,
    val selectedFexPreset: String,
    val soundFonts: List<SettingChoice>,
    val winlatorPath: String,
    val shortcutPath: String,
    val cursorSpeedPercent: Int,
    val cursorLock: Boolean,
    val xInput: Boolean,
    val useDri3: Boolean,
    val useXr: Boolean,
    val xrSupported: Boolean,
    val highRefreshRate: Boolean,
    val softwareSessionUi: Boolean,
    val fileProvider: Boolean,
    val openInBrowser: Boolean,
    val shareClipboard: Boolean,
    val pauseWine: Boolean,
    val removeLoadingBar: Boolean,
    val wineDebug: Boolean,
    val wineDebugChannels: String,
    val customApiKeyEnabled: Boolean,
    val customApiKey: String,
    val contentsUrl: String,
    val wineDebugOptions: List<String>
)

@Stable
interface SettingsCallbacks {
    fun onOpenComponents()
    fun onBox64PresetSelected(id: String)
    fun onFexPresetSelected(id: String)
    fun onInstallSoundFont()
    fun onRemoveSoundFont(name: String)
    fun onChooseWinlatorPath()
    fun onChooseShortcutPath()
    fun onBooleanChanged(key: String, value: Boolean)
    fun onCursorSpeedChanged(percent: Int)
    fun onCustomApiKeyChanged(value: String)
    fun onContentsUrlChanged(value: String)
    fun onWineDebugChannelsChanged(value: String)
    fun onReinstallImageFs()
    fun onPresetAction(kind: String, id: String, action: String)
}

private enum class SettingsPage(val icon: ImageVector, val title: Int, val hint: Int) {
    Interface(Icons.Outlined.Palette, R.string.settings_group_interface, R.string.settings_group_interface_hint),
    Controls(Icons.Outlined.SportsEsports, R.string.l_set_input_controls, R.string.l_set_on_screen_controls_and_controller_profiles),
    Graphics(Icons.Outlined.Speed, R.string.settings_group_graphics, R.string.settings_group_graphics_hint),
    Emulation(Icons.Outlined.Memory, R.string.settings_group_emulation, R.string.settings_group_emulation_hint),
    Audio(Icons.Outlined.MusicNote, R.string.sound, R.string.settings_group_audio_hint),
    Files(Icons.Outlined.FolderOpen, R.string.settings_group_files, R.string.settings_group_files_hint),
    Diagnostics(Icons.Outlined.Description, R.string.settings_group_diagnostics, R.string.settings_group_diagnostics_hint),
    Advanced(Icons.Outlined.Settings, R.string.settings_group_advanced, R.string.settings_group_advanced_hint),
}

private class SettingsState(initial: SettingsModel) {
    var model by mutableStateOf(initial)
    var page by mutableStateOf<SettingsPage?>(null)
}

object SettingsComposeHost {
    @JvmStatic
    fun create(context: Context, model: SettingsModel, callbacks: SettingsCallbacks): ComposeView {
        val state = SettingsState(model)
        return ComposeView(context).apply {
            tag = state
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme { SettingsScreen(state, callbacks) } }
        }
    }

    @JvmStatic
    fun update(view: View?, model: SettingsModel) {
        (view?.tag as? SettingsState)?.model = model
    }

    @JvmStatic
    fun handleBack(view: View?): Boolean {
        if (view == null || view.resources.configuration.isLandscapeTablet) return false
        val state = view.tag as? SettingsState ?: return false
        if (state.page == null) return false
        state.page = null
        return true
    }
}

@Composable
private fun SettingsScreen(state: SettingsState, callbacks: SettingsCallbacks) {
    val model = state.model
    val homeScroll = rememberLazyListState()
    val context = LocalContext.current
    val version = remember(context) { AppUpdater.installedVersion(context) }
    val logPrefs = remember(context) { androidx.preference.PreferenceManager.getDefaultSharedPreferences(context) }
    var logComponents by remember(logPrefs) {
        mutableStateOf(SessionLogs.global(logPrefs))
    }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val split = configuration.isLandscapeTablet
    val selectedPage = state.page ?: SettingsPage.Interface
    BackHandler(enabled = !split && state.page != null) { state.page = null }
    val activity = context as? MainActivity
    var showDriverSaver by remember { mutableStateOf(false) }
    if (showDriverSaver) DriverSaverDialog { showDriverSaver = false }

    if (landscape) KeepLandscapeChromeHidden(activity)

    @Composable
    fun Pane(page: SettingsPage?, modifier: Modifier) {
        LazyColumn(
            state = if (page == null) homeScroll else rememberLazyListState(),
            modifier = modifier,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 30.dp + bottomNavigationContentInset()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            item("title") {
                if (page == null) TabHeading(uiStr(R.string.l_set_settings))
                else if (split) TabHeading(uiStr(page.title), maxLines = 2)
                else SettingsPageHeading(uiStr(page.title)) { state.page = null }
            }
            when (page) {
                null -> {
                    item("build") { SettingsBuildLine(version, AppUpdater.flavor) }
                    fun LazyListScope.pageCard(section: SettingsPage, badge: String? = null) {
                        item(section.name) {
                            SettingsHomeCard(section.icon, uiStr(section.title), uiStr(section.hint), badge,
                                selected = split && section == selectedPage) {
                                state.page = section
                            }
                        }
                    }

                    item("main-heading") { SettingsHomeSection(uiStr(R.string.settings_home_main)) }
                    pageCard(SettingsPage.Interface)
                    if (activity?.areContainersTabsVisible() == false) {
                        item("containers") {
                            SettingsHomeCard(Icons.Outlined.Dns, uiStr(R.string.containers), uiStr(R.string.settings_manage_containers)) {
                                activity.navigateToMainDestination(R.id.main_menu_containers)
                            }
                        }
                    }
                    if (split) pageCard(SettingsPage.Controls)
                    else item("input-controls") {
                        val controls = SettingsPage.Controls
                        SettingsHomeCard(controls.icon, uiStr(controls.title), uiStr(controls.hint)) {
                            activity?.navigateToMainDestination(R.id.main_menu_input_controls)
                        }
                    }
                    pageCard(SettingsPage.Graphics, GpuProfileManager.current(context).title)
                    pageCard(SettingsPage.Emulation)
                    pageCard(SettingsPage.Audio, "SF2".takeIf {
                        model.soundFonts.any { it.id != MidiManager.DEFAULT_SF2_FILE && it.id.endsWith(".sf2", true) }
                    })

                    item("data-heading") { SettingsHomeSection(uiStr(R.string.settings_home_data)) }
                    pageCard(SettingsPage.Files)
                    pageCard(SettingsPage.Diagnostics, "LOG".takeIf { model.wineDebug || logComponents.system || logComponents.componentsEnabled })
                    pageCard(SettingsPage.Advanced)

                    item("app-heading") { SettingsHomeSection(uiStr(R.string.settings_home_app)) }
                    item("update") { AppUpdatePreferenceCard(version) }
                    item("about") {
                        SettingsHomeCard(Icons.Outlined.Info, uiStr(R.string.l_set_about_2), uiStr(R.string.settings_home_about_hint)) {
                            activity?.showAboutDialog()
                        }
                    }
                }
                SettingsPage.Controls -> Unit // Hosted outside the scrolling settings list.
                SettingsPage.Interface -> {
                    item("appearance-title") { SectionTitle(uiStr(R.string.l_set_appearance)) }
                    item("language") { AppLanguagePreferenceCard() }
                    item("theme") { WinlatorThemePreferenceCard() }
                    item("theme-designer") { WinlatorThemeDesignerCard() }
                    item("fullscreen") {
                        var enabled by remember(activity) { mutableStateOf(AppWindowMode.isFullscreen(context)) }
                        GroupCard {
                            ToggleRow(uiStr(R.string.settings_interface_fullscreen), enabled) {
                                activity?.setInterfaceFullscreen(it)
                                enabled = it
                            }
                        }
                    }
                    item("containers-tab") {
                        var visible by remember(activity) { mutableStateOf(activity?.areContainersTabsVisible() ?: true) }
                        GroupCard {
                            ToggleRow(uiStr(R.string.l_set_show_containers_tab), visible) {
                                visible = it
                                activity?.setContainersTabsVisible(it)
                            }
                            GroupDivider()
                            var benchmark by remember(activity) { mutableStateOf(activity?.isBenchmarkTabVisible() ?: false) }
                            ToggleRow(uiStr(R.string.l_show_benchmark_tab), benchmark) {
                                benchmark = it
                                activity?.setBenchmarkTabVisible(it)
                            }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.remove_loading_bar_when_booting_games), model.removeLoadingBar) { callbacks.onBooleanChanged("remove_loading_bar_when_booting_games", it) }
                        }
                    }
                }
                SettingsPage.Graphics -> {
                    item("gpu-profile") { GpuProfilePreferenceCard() }
                    item("refresh-rate") {
                        GroupCard {
                            ToggleRow(stringResource(R.string.high_refresh_rate), model.highRefreshRate) { callbacks.onBooleanChanged("high_refresh_rate_mode", it) }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.l_software_session_ui), model.softwareSessionUi) {
                                callbacks.onBooleanChanged("software_session_ui", it)
                            }
                            Text(uiStr(R.string.l_software_session_ui_hint),
                                modifier = Modifier.padding(start = 15.dp, end = 15.dp, bottom = 12.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item("hud-title") { SectionTitle(uiStr(R.string.l_set_performance_hud)) }
                    item("hud-sensors") { HudSensorsCard() }

                    item("framegen-title") { SectionTitle(uiStr(R.string.l_set_frame_generation)) }
                    item("framegen") { FrameGenPreferenceCard() }
                }
                SettingsPage.Emulation -> {
                    item("components") {
                        NavigationRow(Icons.Outlined.Apps, uiStr(R.string.l_set_components),
                            uiStr(R.string.l_set_wine_proton_dxvk_vkd3d_and_runtimes), callbacks::onOpenComponents)
                    }
                    item("presets-title") { SectionTitle(uiStr(R.string.l_set_presets)) }
                    item("presets") {
                        GroupCard {
                            PresetChoiceRow(
                                title = stringResource(R.string.box64_preset),
                                choices = model.box64Presets,
                                selectedId = model.selectedBox64Preset,
                                kind = "box64",
                                onSelected = callbacks::onBox64PresetSelected,
                                onAction = callbacks::onPresetAction
                            )
                            GroupDivider()
                            PresetChoiceRow(
                                title = stringResource(R.string.fexcore_preset),
                                choices = model.fexPresets,
                                selectedId = model.selectedFexPreset,
                                kind = "fexcore",
                                onSelected = callbacks::onFexPresetSelected,
                                onAction = callbacks::onPresetAction
                            )
                            GroupDivider()
                            var crossPreset by remember(context) { mutableStateOf(Cross86Presets.forNewContainer(context)) }
                            SettingPresetChoice(uiStr(R.string.l_cross86_preset), PresetKind.CROSS86,
                                crossPreset, "settings", settingsRow = true) { id ->
                                Cross86Presets.setDefault(context, id)
                                crossPreset = id
                            }
                        }
                    }

                    item("xserver-title") { SectionTitle(stringResource(R.string.xserver)) }
                    item("xserver") {
                        GroupCard {
                            CursorSpeedRow(model.cursorSpeedPercent, callbacks::onCursorSpeedChanged)
                            GroupDivider()
                            ToggleRow(stringResource(R.string.use_dri3_extension), model.useDri3) { callbacks.onBooleanChanged("use_dri3", it) }
                            if (model.xrSupported) {
                                GroupDivider()
                                ToggleRow(stringResource(R.string.use_xr), model.useXr) { callbacks.onBooleanChanged("use_xr", it) }
                            }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.l_set_capture_external_pointer), model.cursorLock) { callbacks.onBooleanChanged("cursor_lock", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.pause_resume_wine), model.pauseWine) { callbacks.onBooleanChanged("pause_resume_wine", it) }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.l_set_disable_xinput_used_for_exclusive_m), model.xInput) { callbacks.onBooleanChanged("xinput_toggle", it) }
                        }
                    }
                }
                SettingsPage.Audio -> {
                    item("soundfonts") {
                        SoundFontCard(model.soundFonts, callbacks::onInstallSoundFont, callbacks::onRemoveSoundFont)
                    }
                }
                SettingsPage.Files -> {
                    item("file-manager") {
                        NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.l_set_file_manager), null) {
                            activity?.navigateToMainDestination(R.id.main_menu_file_manager)
                        }
                    }
                    item("paths-title") { SectionTitle(uiStr(R.string.l_set_path_settings)) }
                    item("winlator-path") { NavigationRow(Icons.Outlined.Storage, uiStr(R.string.l_set_yurnlator_folder), model.winlatorPath, callbacks::onChooseWinlatorPath) }
                    item("shortcut-path") { NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.l_set_shortcut_export_path), model.shortcutPath, callbacks::onChooseShortcutPath) }
                    item("contents-url") { EditableValueCard(uiStr(R.string.l_set_downloadable_contents_url), model.contentsUrl, callbacks::onContentsUrlChanged) }
                    item("steamgriddb-title") { SectionTitle("SteamGridDB") }
                    item("steamgriddb") {
                        GroupCard {
                            ToggleRow(uiStr(R.string.l_set_set_steamgrid_api_key_cover_art), model.customApiKeyEnabled) { callbacks.onBooleanChanged("enable_custom_api_key", it) }
                        }
                    }
                    if (model.customApiKeyEnabled) {
                        item("api-key") { EditableValueCard(uiStr(R.string.l_set_steamgriddb_api_key), model.customApiKey, callbacks::onCustomApiKeyChanged) }
                    }
                }
                SettingsPage.Diagnostics -> {
                    item("logs-title") { SectionTitle(stringResource(R.string.logs)) }
                    item("logs") {
                        GroupCard {
                            ToggleRow(stringResource(R.string.enable_wine_debug), model.wineDebug) { callbacks.onBooleanChanged("enable_wine_debug", it) }
                            if (model.wineDebug) {
                                GroupDivider()
                                WineDebugChannelsRow(
                                    selectedValue = model.wineDebugChannels,
                                    options = model.wineDebugOptions,
                                    onSave = callbacks::onWineDebugChannelsChanged
                                )
                            }
                            GroupDivider()
                            SystemAndComponentLogs(logComponents) {
                                logComponents = it
                                val editor = logPrefs.edit()
                                it.saveSystemAndComponents(editor)
                                editor.apply()
                            }
                        }
                    }
                }
                SettingsPage.Advanced -> {
                    item("gpu-drivers") {
                        NavigationRow(Icons.Outlined.Download, uiStr(R.string.l_set_save_gpu_drivers_to_storage),
                            uiStr(R.string.l_set_every_driver_author_s_builds_as, DeveloperOptions.FOLDER)) { showDriverSaver = true }
                    }
                    item("experimental-title") { SectionTitle(stringResource(R.string.experimental)) }
                    item("experimental") {
                        GroupCard {
                            ToggleRow(stringResource(R.string.enable_file_provider), model.fileProvider) { callbacks.onBooleanChanged("enable_file_provider", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.open_with_android_browser), model.openInBrowser) { callbacks.onBooleanChanged("open_with_android_browser", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.share_android_clipboard), model.shareClipboard) { callbacks.onBooleanChanged("share_android_clipboard", it) }
                        }
                    }
                    item("imagefs-title") { SectionTitle(stringResource(R.string.imagefs)) }
                    item("imagefs") { NavigationRow(Icons.Outlined.Refresh, stringResource(R.string.reinstall_imagefs), null, callbacks::onReinstallImageFs) }
                }
            }
        }
    }

    if (split || state.page == SettingsPage.Controls) {
        Row(Modifier.fillMaxSize()) {
            if (split) {
                val menuWidth = (configuration.screenWidthDp.dp * .32f).coerceIn(260.dp, 420.dp)
                Pane(null, Modifier.width(menuWidth).fillMaxHeight())
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val detail = Modifier.weight(1f).fillMaxHeight()
            if (selectedPage == SettingsPage.Controls) {
                Column(detail) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        if (split) TabHeading(uiStr(selectedPage.title), maxLines = 2)
                        else SettingsPageHeading(uiStr(selectedPage.title)) { state.page = null }
                    }
                    AndroidFragment<InputControlsFragment>(modifier = Modifier.fillMaxSize())
                }
            } else key(selectedPage) { Pane(selectedPage, detail) }
        }
    } else {
        Pane(state.page, Modifier.fillMaxSize())
    }
}

@Composable
internal fun DriverSection(ru: String, en: String = ru) {
    Text(if (LocalConfiguration.current.locales[0].language == "ru") ru else en,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        modifier = Modifier.padding(start = 3.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val appearance = WinlatorThemeManager.appearance(context)
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) { Column { content() } }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable
private fun NavigationRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val appearance = WinlatorThemeManager.appearance(context)
    val shape = MaterialTheme.shapes.medium
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIcon(icon)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector) {
    Surface(Modifier.size(38.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun CursorSpeedRow(value: Int, onChanged: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(10, 500).toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiStr(R.string.l_set_cursor_speed), modifier = Modifier.weight(1f))
            SettingsBadge("${draft.roundToInt()}%")
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onChanged(draft.roundToInt()) },
            valueRange = 10f..500f
        )
    }
}

@Composable
internal fun PresetChoiceRow(
    title: String,
    choices: List<SettingChoice>,
    selectedId: String,
    kind: String,
    onSelected: (String) -> Unit,
    canRemove: Boolean = true,
    onAction: (String, String, String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId } ?: choices.firstOrNull()

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = { expanded = !expanded },
                modifier = Modifier.weight(1f),
                color = androidx.compose.ui.graphics.Color.Transparent
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallIcon(Icons.Outlined.Settings)
                    Spacer(Modifier.width(11.dp))
                    SettingSelection(title, selected?.let { presetLabel(it.id, it.name) }.orEmpty(), forceBadge = true)
                }
            }
            Box {
                IconButton(onClick = { actionsOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, uiStr(R.string.l_set_preset_actions))
                }
                DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.l_set_create_new)) },
                        leadingIcon = { Icon(Icons.Outlined.Add, null) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, "", "add")
                        }
                    )
                    if (selectedId.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.l_set_clone)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "duplicate")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.l_set_edit)) },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "edit")
                            }
                        )
                        if (canRemove) DropdownMenuItem(
                            text = { Text(uiStr(R.string.l_set_delete)) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "remove")
                            }
                        )
                    }
                }
            }
        }

        if (expanded) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
            choices.forEach { choice ->
                Surface(
                    onClick = {
                        onSelected(choice.id)
                        expanded = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    color = androidx.compose.ui.graphics.Color.Transparent
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 62.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            choice.name,
                            modifier = Modifier.weight(1f),
                            color = if (choice.id == selectedId) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (choice.id == selectedId) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (choice.id == selectedId) Text("✓", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun WineDebugChannelsRow(
    selectedValue: String,
    options: List<String>,
    onSave: (String) -> Unit
) {
    var dialogOpen by remember { mutableStateOf(false) }
    val selectedChannels = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val summary = when {
        selectedChannels.isEmpty() -> uiStr(R.string.l_set_no_channels_selected)
        selectedChannels.size <= 3 -> selectedChannels.joinToString(", ")
        else -> selectedChannels.take(3).joinToString(", ") + " +${selectedChannels.size - 3}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { dialogOpen = true }
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingSelection(uiStr(R.string.l_set_wine_debug_channels), summary)
    }

    if (dialogOpen) {
        WineDebugChannelsDialog(
            selectedValue = selectedValue,
            options = options,
            onDismiss = { dialogOpen = false },
            onApply = {
                dialogOpen = false
                onSave(it)
            }
        )
    }
}

@Composable
private fun WineDebugChannelsDialog(
    selectedValue: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val selectedAtOpen = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    var allOptions by remember(options, selectedValue) { mutableStateOf((selectedAtOpen + options).distinct()) }
    var selected by remember(selectedValue) { mutableStateOf(selectedAtOpen.toSet()) }
    var query by remember { mutableStateOf("") }
    val catalog = com.winlator.cmod.session.LogCatalog.get(LocalContext.current)
    val ru = LocalConfiguration.current.locales[0].language == "ru"
    val groups = remember(allOptions, ru) {
        val known = catalog.wine.associate { it.label(ru) to it.values }
        val extra = allOptions - catalog.channels.toSet()
        if (extra.isEmpty()) known else known + ((if (ru) "Другие каналы" else "Other channels") to extra)
    }
    var expanded by remember { mutableStateOf(setOfNotNull(groups.keys.firstOrNull())) }
    val filtered = remember(groups, query) {
        groups.mapValues { (title, names) ->
            if (title.contains(query.trim(), true)) names else names.filter { it.contains(query.trim(), true) }
        }.filterValues { it.isNotEmpty() }
    }

    val listState = rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(query) { listState.scrollToItem(0) }
    com.winlator.cmod.ui.components.StableInputSheet(
        onDismissRequest = onDismiss,
        landscape = false,
        minimumHeight = 240.dp,
        showCloseButton = false,
        swipeDismissAtTop = { !listState.canScrollBackward },
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.l_set_wine_debug_channels), modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = onDismiss) { Text(uiStr(R.string.l_qm_cancel)) }
                TextButton(onClick = { onApply(allOptions.filter { it in selected }.joinToString(",")) }) {
                    Text(uiStr(R.string.l_qm_apply))
                }
            }
        }
    ) { _ ->
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(uiStr(R.string.l_set_search_channels)) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            val channel = query.trim()
            if (channel.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]{0,63}")) && channel !in allOptions) {
                TextButton(onClick = {
                    allOptions = listOf(channel) + allOptions
                    selected = selected + channel
                    query = ""
                }) { Text(uiStr(R.string.l_log_add_channel, channel)) }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
                filtered.forEach { (title, names) ->
                    val open = query.isNotBlank() || title in expanded
                    item("group/$title") {
                        Row(Modifier.fillMaxWidth().clickable {
                            expanded = if (open) expanded - title else expanded + title
                        }, verticalAlignment = Alignment.CenterVertically) {
                            val count = names.count { it in selected }
                            Checkbox(count == names.size, { checked ->
                                selected = if (checked) selected + names else selected - names.toSet()
                            })
                            Text(title, Modifier.weight(1f).padding(vertical = 12.dp))
                            Text("$count / ${names.size}  " + if (open) "▴" else "▾")
                        }
                    }
                    if (open) items(names, key = { "$title/$it" }) { channel ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = selected.toMutableSet().apply {
                                        if (!add(channel)) remove(channel)
                                    }
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = channel in selected,
                                onCheckedChange = { checked ->
                                    selected = selected.toMutableSet().apply {
                                        if (checked) add(channel) else remove(channel)
                                    }
                                }
                            )
                            val heavy = channel in listOf("all", "trace", "relay", "snoop")
                            Text(channel + if (!heavy) "" else if (ru) " · большой лог" else " · large log",
                                modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoundFontCard(choices: List<SettingChoice>, onInstall: () -> Unit, onRemove: (String) -> Unit) {
    GroupCard {
        choices.forEachIndexed { index, choice ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(choice.name) }) { Icon(Icons.Outlined.DeleteOutline, null) }
            }
            if (index != choices.lastIndex) GroupDivider()
        }
        Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(7.dp))
            Text(uiStr(R.string.l_set_install_soundfont))
        }
    }
}

@Composable
private fun EditableValueCard(label: String, initial: String, onSave: (String) -> Unit) {
    GroupCard { EditableInlineValue(label, initial, onSave) }
}

@Composable
private fun EditableInlineValue(label: String, initial: String, onSave: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value, onValueChange = { value = it }, label = { Text(label) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium
        )
        Button(onClick = { onSave(value) }, modifier = Modifier.align(Alignment.End)) { Text(uiStr(R.string.l_set_save)) }
    }
}
