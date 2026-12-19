package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

@Composable
internal fun PreloadSetting(mode: String, inherit: Boolean, change: (String) -> Unit) {
    val choices = linkedMapOf<String, String>()
    if (inherit) choices[""] = uiStr(R.string.l_lbl_as_container)
    choices["off"] = uiStr(R.string.disabled)
    choices["light"] = uiStr(R.string.preload_light)
    choices["extended"] = uiStr(R.string.preload_full)
    choices["auto"] = uiStr(R.string.preload_auto)
    SettingMappedChoice(uiStr(R.string.preload_title), mode, choices, inline = false,
        summary = choices[mode]?.substringAfter('·')?.trim(), onSelectedId = change)
}
