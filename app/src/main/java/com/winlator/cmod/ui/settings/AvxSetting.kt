package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import com.winlator.cmod.R
import com.winlator.cmod.core.AvxMode
import com.winlator.cmod.ui.uiStr

@Composable
internal fun AvxSetting(cross: Boolean, mode: String, inherited: String? = null, change: (String) -> Unit) {
    val choices = linkedMapOf(AvxMode.AUTO to uiStr(R.string.l_qm_auto),
        AvxMode.ON to if (cross) "AVX + AVX2" else uiStr(R.string.enabled))
    if (cross) choices[AvxMode.AVX_ONLY] = uiStr(R.string.avx_only)
    choices[AvxMode.OFF] = uiStr(R.string.l_qm_off)
    if (inherited != null) {
        val value = choices[inherited] ?: choices.getValue(AvxMode.AUTO)
        choices[AvxMode.INHERIT] = uiStr(R.string.l_lbl_container_default) + " · " + value
    }
    val shown = choices[mode] ?: choices.getValue(AvxMode.AUTO)
    SettingsDivider()
    SettingChoice(if (cross) "AVX (Cross86)" else "AVX (FEX)", shown, choices.values.toList(),
        supportingText = uiStr(if (cross) R.string.avx_cross_hint else R.string.avx_fex_hint),
        showHelp = false, summary = shown, inline = true) { selected ->
        choices.entries.firstOrNull { it.value == selected }?.let { change(it.key) }
    }
}
