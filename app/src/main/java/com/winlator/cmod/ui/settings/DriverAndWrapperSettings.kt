package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.ThemedTextButton
import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.R
import com.winlator.cmod.contents.DriverOrigins
import com.winlator.cmod.contents.FristOneRrPair
import com.winlator.cmod.contents.WrapperManager
import com.winlator.cmod.core.DownloadTracker
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.GpuVendor
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun fristOneRrGraphicsConfig(config: String, wrapper: String): String =
    writeConfig(writeConfig(config, "wrapper", wrapper, ';'), "bcnEmulation", "none", ';')

@Composable
internal fun DriverAndWrapperSettings(
    driver: String,
    wrapper: String,
    bcnEmulation: String,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    onInstallDriver: (DriverOption) -> Unit,
    onDriverSelected: (String) -> Unit,
    onWrapperSelected: (String) -> Unit,
    onPairSelected: (FristOneRrPair.Installed) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mali = remember(context) { GpuProfileManager.detect(context).vendor == GpuVendor.ARM }
    var previousDriver by remember { mutableStateOf(driver) }
    var previousWrapper by remember { mutableStateOf(wrapper) }
    var offerPair by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(driver, wrapper) {
        val driverChanged = !previousDriver.equals(driver, ignoreCase = true)
        val wrapperChanged = previousWrapper != wrapper
        previousDriver = driver
        previousWrapper = wrapper
        if (!mali || (!driverChanged && !wrapperChanged)) return@LaunchedEffect

        val option = catalog?.drivers?.firstOrNull { it.id.equals(driver, ignoreCase = true) }
        val origin = DriverOrigins.urlFor(context, driver)
        val fristDriver = option?.sourceId == FristOneRrPair.DRIVER_SOURCE ||
            listOf(driver, option?.label, origin).any { it?.contains("FristOneRR", ignoreCase = true) == true }
        val fristWrapper = wrapper == WrapperManager.FRIST
        val paired = fristWrapper && bcnEmulation == "none" && FristOneRrPair.isCompatible(driver, option?.label, origin)
        if (!paired && ((driverChanged && fristDriver) || (wrapperChanged && fristWrapper))) {
            failed = false
            offerPair = true
        }
    }

    if (catalog != null) {
        SettingDriverChoice("Driver Version", driver, catalog.drivers, installing, onInstallDriver, onDriverSelected)
        SettingsDivider()
    }
    SettingWrapperChoice(wrapper, onWrapperSelected)

    if (offerPair) {
        val activeDownload = DownloadTracker.state(FristOneRrPair.DRIVER_DOWNLOAD_KEY)
            ?: DownloadTracker.state(WrapperManager.downloadKey(WrapperManager.FRIST))
        val percent = activeDownload?.percent ?: -1
        AppearanceAlertDialog(
            onDismissRequest = { if (!applying) offerPair = false },
            title = { Text(uiStr(R.string.l_mali_pair_title)) },
            text = {
                Column {
                    Text(uiStr(if (failed) R.string.l_mali_pair_failed else R.string.l_mali_pair_auto))
                    if (applying) {
                        if (percent >= 0) LinearProgressIndicator(
                            progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(),
                        ) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                ThemedTextButton(enabled = !applying, onClick = {
                    applying = true
                    failed = false
                    scope.launch {
                        try {
                            val pair = withContext(Dispatchers.IO) { FristOneRrPair.installMissing(context, driver) }
                            if (pair == null) failed = true
                            else {
                                previousDriver = pair.driver
                                previousWrapper = pair.wrapper
                                onPairSelected(pair)
                                offerPair = false
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            android.util.Log.w("FristOneRrPair", "Could not install GPU pair", error)
                            failed = true
                        } finally {
                            applying = false
                        }
                    }
                }) { Text(uiStr(R.string.l_mali_pair_apply)) }
            },
            dismissButton = {
                TextButton(enabled = !applying, onClick = { offerPair = false }) { Text(uiStr(R.string.l_qm_cancel)) }
            },
        )
    }
}
