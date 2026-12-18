package com.winlator.cmod.ui.onboarding

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.OnboardingActivity
import com.winlator.cmod.contents.DriverSources
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.fexcore.FEXCorePreset
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.AppWindowMode
import com.winlator.cmod.ui.settings.newContainerEnvironment
import com.winlator.cmod.ui.theme.WinZTheme
import org.json.JSONObject

@Immutable
data class OnboardingComponent @JvmOverloads constructor(
    val id: String,
    val type: String,
    val name: String,
    val installed: Boolean,
    val recommended: Boolean,
    val removable: Boolean,
    val runtimeIdentifier: String? = null,
    val inUse: Boolean = false,
    val bundled: Boolean = false,
    /** Publisher shown in the download screen's author selector (driver author / content source). */
    val author: String? = null,
    val driverSourceId: String? = null
)

interface OnboardingCallbacks {
    fun onInstall(componentId: String)
    fun onRemove(componentId: String)
    fun onInstallBundledRuntime()
    fun onRemoveBundledRuntime()
    fun onBrowseLocal()
    fun onBrowseDriver()
    fun onDriverSourcesChanged()
    fun onRuntimeSelected(runtimeIdentifier: String)
    fun onRequestPermissions()
    fun onRetryCore()
    fun onCloseComponents()
}

class OnboardingComposeController internal constructor(
    private val coreReady: MutableState<Boolean>,
    private val coreProgress: MutableState<Int>,
    private val bundledWineInstalled: MutableState<Boolean>,
    private val bundledWineInUse: MutableState<Boolean>,
    private val components: MutableState<List<OnboardingComponent>>,
    private val installingId: MutableState<String?>,
    private val installingLabel: MutableState<String?>,
    private val installingProgress: MutableState<Int>,
    private val preparationFailed: MutableState<Boolean>
) {
    fun updateCore(ready: Boolean, progress: Int) {
        coreReady.value = ready
        coreProgress.value = progress.coerceIn(0, 100)
    }

    fun updateBundledRuntime(installed: Boolean, inUse: Boolean) {
        bundledWineInstalled.value = installed
        bundledWineInUse.value = inUse
    }

    fun setComponents(value: List<OnboardingComponent>) {
        components.value = value.toList()
    }

    fun setInstallBusy(componentId: String?, busy: Boolean) {
        installingId.value = if (busy) componentId else null
        if (busy) {
            installingLabel.value = null
            installingProgress.value = -1
        } else {
            installingLabel.value = null
            installingProgress.value = -1
        }
    }

    fun updateInstallProgress(label: String?, progress: Int) {
        installingLabel.value = label
        installingProgress.value = progress.coerceIn(-1, 100)
    }

    fun setPreparationFailed(failed: Boolean) {
        preparationFailed.value = failed
    }
}

object OnboardingComposeHost {
    @JvmStatic
    fun attach(
        activity: ComponentActivity,
        initialCoreReady: Boolean,
        initialCoreProgress: Int,
        initialBundledWineInstalled: Boolean,
        initialBundledWineInUse: Boolean,
        componentManagerMode: Boolean,
        callbacks: OnboardingCallbacks
    ): OnboardingComposeController {
        val ready = mutableStateOf(initialCoreReady)
        val progress = mutableStateOf(initialCoreProgress)
        val bundledInstalled = mutableStateOf(initialBundledWineInstalled)
        val bundledInUse = mutableStateOf(initialBundledWineInUse)
        val components = mutableStateOf<List<OnboardingComponent>>(emptyList())
        val installing = mutableStateOf<String?>(null)
        val installLabel = mutableStateOf<String?>(null)
        val installProgress = mutableStateOf(-1)
        val containerPreparing = mutableStateOf(false)
        val containerReady = mutableStateOf(false)
        val preparationFailed = mutableStateOf(false)
        val controller = OnboardingComposeController(
            ready,
            progress,
            bundledInstalled,
            bundledInUse,
            components,
            installing,
            installLabel,
            installProgress,
            preparationFailed
        )

        applyAppFullscreen(activity)
        activity.setContent {
            WinZTheme {
                if (componentManagerMode) {
                    LaunchedEffect(DriverSources.revision.intValue) { callbacks.onDriverSourcesChanged() }
                    OnboardingComponentsScreen(
                        ready = ready,
                        progress = progress,
                        bundledInstalled = bundledInstalled,
                        bundledInUse = bundledInUse,
                        all = components.value,
                        installing = installing.value,
                        installingLabel = installLabel.value,
                        installingProgress = installProgress.value,
                        managerMode = true,
                        onBack = callbacks::onCloseComponents,
                        onContinue = callbacks::onCloseComponents,
                        cb = callbacks,
                    )
                } else {
                    val runtimeReady = ready.value && bundledInstalled.value
                    val prepare = {
                        prepareInitialContainer(activity, OnboardingActivity.DEFAULT_INITIAL_RUNTIME_IDENTIFIER,
                            containerPreparing, containerReady, preparationFailed)
                    }
                    LaunchedEffect(runtimeReady) {
                        if (runtimeReady && !containerReady.value) prepare()
                    }
                    InitialContainerDialog(
                        coreReady = ready.value,
                        coreProgress = progress.value,
                        containerReady = containerReady.value,
                        failed = preparationFailed.value,
                        retry = { if (runtimeReady) prepare() else callbacks.onRetryCore() },
                        continueToApp = callbacks::onRequestPermissions,
                    )
                }
            }
        }
        AppWindowMode.installContentInsets(activity.findViewById(android.R.id.content))
        return controller
    }
}

private fun prepareInitialContainer(
    activity: ComponentActivity,
    runtimeIdentifier: String,
    preparing: MutableState<Boolean>,
    ready: MutableState<Boolean>,
    failed: MutableState<Boolean>,
) {
    if (preparing.value || ready.value || runtimeIdentifier.isBlank()) return

    failed.value = false
    val manager = ContainerManager(activity)
    if (manager.containers.isNotEmpty()) {
        ready.value = true
        return
    }

    val contents = ContentsManager(activity).apply { syncContents() }
    val wineInfo = WineInfo.fromIdentifier(activity, contents, runtimeIdentifier)
    if (wineInfo.path.isNullOrBlank()) {
        failed.value = true
        Toast.makeText(activity, uiStr(R.string.l_ob_the_selected_wine_proton_layer_is), Toast.LENGTH_LONG).show()
        return
    }

    preparing.value = true
    ready.value = false
    try {
        val defaultDriver = GpuProfileManager.defaultGraphicsDriverVersion(activity)
        val graphicsConfig = GpuProfileManager.defaultGraphicsDriverConfig(activity).replace(
            ";version=;",
            ";version=$defaultDriver;"
        )
        val data = JSONObject().apply {
            put("name", "Container-${manager.nextContainerId}")
            put("screenSize", Container.DEFAULT_SCREEN_SIZE)
            put("envVars", newContainerEnvironment(GpuProfileManager.defaultEnvVars(activity)))
            put("graphicsDriver", Container.DEFAULT_GRAPHICS_DRIVER)
            put("graphicsDriverConfig", graphicsConfig)
            put("rendererNative", false)
            put("rendererPresentMode", "fifo")
            put("dxwrapper", Container.DEFAULT_DXWRAPPER)
            put("dxwrapperConfig", Container.DEFAULT_DXWRAPPERCONFIG)
            put("audioDriver", Container.DEFAULT_AUDIO_DRIVER)
            put("emulator", if (wineInfo.isArm64EC) "FEXCore" else "Box64")
            put("wincomponents", Container.DEFAULT_WINCOMPONENTS)
            put("drives", Container.DEFAULT_DRIVES)
            put("box64Version", if (wineInfo.isArm64EC) DefaultVersion.WOWBOX64 else DefaultVersion.BOX64)
            put("box64Preset", Box64Preset.COMPATIBILITY)
            put("fexcoreVersion", DefaultVersion.FEXCORE)
            put("fexcorePreset", FEXCorePreset.INTERMEDIATE)
            put("wineVersion", runtimeIdentifier)
        }

        manager.createContainerAsync(data, contents) { created ->
            preparing.value = false
            if (created == null) {
                failed.value = true
                Toast.makeText(activity, uiStr(R.string.l_ob_unable_to_create_the_first_container), Toast.LENGTH_LONG).show()
            } else {
                ready.value = true
            }
        }
    } catch (_: Exception) {
        preparing.value = false
        failed.value = true
        Toast.makeText(activity, uiStr(R.string.l_ob_unable_to_prepare_the_first_container), Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun InitialContainerDialog(
    coreReady: Boolean,
    coreProgress: Int,
    containerReady: Boolean,
    failed: Boolean,
    retry: () -> Unit,
    continueToApp: () -> Unit,
) {
    AppearanceAlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(uiStr(R.string.l_ob_first_container)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    containerReady -> Text(uiStr(R.string.l_ob_yurnlator_needs_storage_and_notification_access))
                    failed -> Text(uiStr(R.string.l_ob_unable_to_prepare_the_first_container))
                    else -> {
                        Text(uiStr(R.string.l_ob_preparing_environment))
                        if (coreReady) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress = { coreProgress / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            when {
                containerReady -> TextButton(onClick = continueToApp) { Text(uiStr(R.string.l_ob_grant_permissions)) }
                failed -> TextButton(onClick = retry) { Text(uiStr(R.string.l_ob_retry_preparation)) }
            }
        },
    )
}
