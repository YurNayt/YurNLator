package com.winlator.cmod.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.R
import com.winlator.cmod.contents.DriverOrigins
import com.winlator.cmod.contents.WrapperManager
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.GpuVendor
import com.winlator.cmod.ui.uiStr

private enum class CompanionPicker { Driver, Wrapper }

@Composable
internal fun DriverAndWrapperSettings(
    driver: String,
    wrapper: String,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    onInstallDriver: (DriverOption) -> Unit,
    onDriverSelected: (String) -> Unit,
    onWrapperSelected: (String) -> Unit,
) {
    val context = LocalContext.current
    val mali = remember(context) { GpuProfileManager.detect(context).vendor == GpuVendor.ARM }
    var previousDriver by remember { mutableStateOf(driver) }
    var previousWrapper by remember { mutableStateOf(wrapper) }
    var suggestion by remember { mutableStateOf<CompanionPicker?>(null) }
    var openedFromSuggestion by remember { mutableStateOf<CompanionPicker?>(null) }
    var driverRequest by remember { mutableIntStateOf(0) }
    var wrapperRequest by remember { mutableIntStateOf(0) }

    LaunchedEffect(driver, wrapper) {
        val driverChanged = !previousDriver.equals(driver, ignoreCase = true)
        val wrapperChanged = previousWrapper != wrapper
        previousDriver = driver
        previousWrapper = wrapper
        if (!mali || (!driverChanged && !wrapperChanged)) return@LaunchedEffect

        val selection = if (driverChanged) CompanionPicker.Driver else CompanionPicker.Wrapper
        val fromSuggestion = openedFromSuggestion == selection
        openedFromSuggestion = null
        if (fromSuggestion) return@LaunchedEffect

        val option = catalog?.drivers?.firstOrNull { it.id.equals(driver, ignoreCase = true) }
        val fristDriver = option?.sourceId == "builtin:panvk-frist" ||
            listOf(driver, option?.label, DriverOrigins.urlFor(context, driver)).any {
                it?.contains("FristOneRR", ignoreCase = true) == true
            }
        suggestion = when {
            driverChanged && fristDriver && !WrapperManager.hasOwnBcn(wrapper) -> CompanionPicker.Wrapper
            wrapperChanged && wrapper.isNotBlank() && wrapper != WrapperManager.BUILTIN_ID && !fristDriver ->
                CompanionPicker.Driver
            else -> null
        }
    }

    if (catalog != null) {
        SettingDriverChoice("Driver Version", driver, catalog.drivers, installing, onInstallDriver, driverRequest, onDriverSelected)
        SettingsDivider()
    }
    SettingWrapperChoice(wrapper, wrapperRequest, onWrapperSelected)

    suggestion?.let { picker ->
        val chooseWrapper = picker == CompanionPicker.Wrapper
        val message = when {
            chooseWrapper -> R.string.l_mali_pair_wrapper
            WrapperManager.hasOwnBcn(wrapper) -> R.string.l_mali_pair_driver_own_bcn
            else -> R.string.l_mali_pair_driver
        }
        AlertDialog(
            onDismissRequest = { suggestion = null },
            title = { Text(uiStr(R.string.l_mali_pair_title)) },
            text = { Text(uiStr(message)) },
            confirmButton = {
                TextButton(enabled = chooseWrapper || catalog != null, onClick = {
                    suggestion = null
                    openedFromSuggestion = picker
                    if (chooseWrapper) wrapperRequest++ else driverRequest++
                }) {
                    Text(uiStr(if (chooseWrapper) R.string.l_wrp_vulkan_wrapper else R.string.l_rt_gpu_driver))
                }
            },
            dismissButton = {
                TextButton(onClick = { suggestion = null }) { Text(uiStr(R.string.l_qm_cancel)) }
            },
        )
    }
}
