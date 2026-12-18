package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.R
import com.winlator.cmod.contents.PanVkTargets
import com.winlator.cmod.core.GpuProfileManager
import com.winlator.cmod.core.GpuVendor
import com.winlator.cmod.ui.uiStr

private class PendingDriver(val target: String, val apply: () -> Unit)

/** Keep the previous selection untouched until the user explicitly accepts the risk. */
@Composable
internal fun rememberPanVkChoice(): (String, String?, () -> Unit) -> Unit {
    val gpu = GpuProfileManager.detect(LocalContext.current)
    var pending by remember { mutableStateOf<PendingDriver?>(null) }
    pending?.let { choice ->
        AppearanceAlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(uiStr(R.string.l_rt_gpu_driver)) },
            text = { Text(uiStr(R.string.panvk_warning, choice.target, gpu.renderer)) },
            confirmButton = {
                TextButton(onClick = { pending = null; choice.apply() }) { Text(uiStr(R.string.panvk_keep)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(uiStr(R.string.panvk_revert)) }
            }
        )
    }
    return { name, source, apply ->
        val target = if (gpu.vendor == GpuVendor.ARM) PanVkTargets.warningTarget(gpu.renderer, name, source) else null
        if (target == null) apply() else pending = PendingDriver(target, apply)
    }
}
