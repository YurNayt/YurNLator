package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.winlator.cmod.R
import com.winlator.cmod.ui.components.ChoiceOption
import com.winlator.cmod.ui.uiStr
import java.io.File

/**
 * How Wine synchronizes the game's threads, stored as environment variables:
 *   esync      WINEESYNC=1 (Winlator's default, fast, works on every phone)
 *   ntsync     WINEESYNC=1 + WINENTSYNC=1 / PROTON_USE_NTSYNC=1 (fastest; needs /dev/ntsync in the
 *              phone's kernel, Wine falls back to esync without it)
 *   wineserver WINEESYNC=0 (slowest, most compatible: for games that hang with esync)
 * fsync is not offered: it needs futex_waitv, which Android doesn't allow apps to use.
 */
internal object SyncMode {
    const val ESYNC = "esync"
    const val NTSYNC = "ntsync"
    const val WINESERVER = "wineserver"

    private val KEYS = listOf("WINEESYNC", "WINENTSYNC", "PROTON_USE_NTSYNC", "PROTON_NO_ESYNC", "WINEFSYNC")

    /** True when the phone's kernel exposes the ntsync driver. */
    val ntsyncSupported: Boolean by lazy { runCatching { File("/dev/ntsync").exists() }.getOrDefault(false) }

    fun of(env: String): String = when {
        envValue(env, "WINENTSYNC") == "1" || envValue(env, "PROTON_USE_NTSYNC") == "1" -> NTSYNC
        envValue(env, "WINEESYNC") == "0" -> WINESERVER
        else -> ESYNC
    }

    fun apply(env: String, mode: String): String {
        var out = env
        KEYS.forEach { out = envPut(out, it, null) }
        return when (mode) {
            NTSYNC -> envPut(envPut(envPut(out, "WINEESYNC", "1"), "WINENTSYNC", "1"), "PROTON_USE_NTSYNC", "1")
            WINESERVER -> envPut(envPut(out, "WINEESYNC", "0"), "PROTON_NO_ESYNC", "1")
            else -> envPut(out, "WINEESYNC", "1")
        }
    }
}

@Composable
internal fun SettingSyncChoice(env: String, note: String? = null, onChanged: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = SyncMode.of(env)
    val hint = when {
        current == SyncMode.NTSYNC && !SyncMode.ntsyncSupported -> uiStr(R.string.l_sync_this_phone_s_kernel_has_no)
        else -> note
    }
    SettingChoiceRow("Sync", current, hint, expanded = open) { open = !open }
    val options = buildList {
        add(ChoiceOption(SyncMode.ESYNC, "esync", uiStr(R.string.l_sync_fast_works_on_every_phone_default)))
        if (SyncMode.ntsyncSupported || current == SyncMode.NTSYNC) {
            add(ChoiceOption(SyncMode.NTSYNC, "ntsync",
                if (SyncMode.ntsyncSupported) uiStr(R.string.l_sync_fastest_uses_the_kernel_driver_wine)
                else uiStr(R.string.l_sync_not_supported_by_this_phone_s)))
        }
        add(ChoiceOption(SyncMode.WINESERVER, "wineserver", uiStr(R.string.l_sync_slowest_most_compatible_try_it_if)))
    }
    InlineChoiceOptions(open, options, current) {
        if (open) {
            open = false
            onChanged(SyncMode.apply(env, it.value))
        }
    }
}
