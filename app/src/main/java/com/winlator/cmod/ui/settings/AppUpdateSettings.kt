package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.SequentialScrollColumn
import com.winlator.cmod.ui.components.sequentialScrollChild

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import com.winlator.cmod.ui.theme.ThemedButton as Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedOutlinedButton as OutlinedButton
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.AppUpdater
import com.winlator.cmod.core.AppUpdater.Transfer
import com.winlator.cmod.ui.components.DownloadProgress
import com.winlator.cmod.ui.components.KeepDialogFullscreen
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.components.ThemedChoiceChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Settings > Update: checks the GitHub releases (stable by default, test builds on request) and
 * installs the same variant as the installed app (standard, AnTuTu…), so it updates in place.
 */
@Composable
fun AppUpdatePreferenceCard(version: String) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val state by AppUpdater.state.collectAsState()
    val dev = remember(context, state.channelRevision) { AppUpdater.devChannel(context) }
    val transfer = state.transfer
    val subtitle = when (transfer) {
        is Transfer.Downloading -> null
        is Transfer.Ready -> uiStr(R.string.l_upd_ready)
        is Transfer.Failed -> uiStr(R.string.l_upd_download_failed)
        null -> uiStr(if (dev) R.string.l_upd_dev else R.string.l_upd_stable)
    }
    SettingsHomeCard(
        icon = Icons.Outlined.SystemUpdate,
        title = uiStr(R.string.l_upd_title),
        subtitle = subtitle,
        badge = if (transfer == null) version.substringAfterLast('-') else null,
        error = transfer is Transfer.Failed,
        progress = if (transfer is Transfer.Downloading) {
            { DownloadProgress(AppUpdater.DOWNLOAD_KEY) }
        } else null
    ) {
        UpdateNotice.openSheet()
        open = true
    }
    if (open) AppUpdateSheet { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppUpdateSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { UpdateNotice.closeSheet() }
    }
    var dev by remember { mutableStateOf(AppUpdater.devChannel(context)) }
    val transfer = AppUpdater.state.collectAsState().value.transfer
    var check by remember { mutableStateOf<AppUpdater.Check?>(null) }
    var checkRevision by remember { mutableStateOf(0) }

    fun checkAgain() {
        AppUpdater.clearResult()
        check = null
        checkRevision++
    }

    fun selectChannel(next: Boolean) {
        if (dev == next || AppUpdater.transfer is Transfer.Downloading) return
        AppUpdater.setDevChannel(context, next)
        dev = next
        checkAgain()
    }

    LaunchedEffect(dev, checkRevision, transfer) {
        when (transfer) {
            is Transfer.Ready -> AppUpdater.installOnce(context, transfer)
            null -> {
                val revision = checkRevision
                val result = withContext(Dispatchers.IO) { AppUpdater.check(context, dev) }
                if (revision == checkRevision && AppUpdater.transfer == null) {
                    check = result
                    UpdateNotice.manualResult(result)
                }
            }
            else -> Unit
        }
    }

    MotionSheet(onDismissRequest = onDismiss) { _ ->
        KeepDialogFullscreen()
        SequentialScrollColumn(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
            verticalContentPadding = 8.dp,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(uiStr(R.string.l_upd_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(uiStr(R.string.l_upd_installed, AppUpdater.installedVersion(context), AppUpdater.flavor),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val canSwitchChannel = transfer !is Transfer.Downloading
                ThemedChoiceChip(accentFill = false, selected = !dev, enabled = canSwitchChannel,
                    onClick = { selectChannel(false) }, label = { Text(uiStr(R.string.l_upd_stable)) })
                ThemedChoiceChip(accentFill = false, selected = dev, enabled = canSwitchChannel,
                    onClick = { selectChannel(true) }, label = { Text(uiStr(R.string.l_upd_dev)) })
            }
            Text(uiStr(if (dev) R.string.l_upd_dev_hint else R.string.l_upd_stable_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (dev) Text(uiStr(R.string.l_upd_dev_variants), style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)

            when (transfer) {
                null -> when (val c = check) {
                    null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(uiStr(R.string.l_upd_checking))
                    }
                    is AppUpdater.Check.UpToDate -> {
                        Text(uiStr(R.string.l_upd_up_to_date), fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { checkAgain() }) { Text(uiStr(R.string.l_upd_check_again)) }
                    }
                    is AppUpdater.Check.NoRelease -> {
                        Text(uiStr(R.string.l_upd_no_release), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { checkAgain() }) { Text(uiStr(R.string.l_upd_check_again)) }
                    }
                    is AppUpdater.Check.Failed -> {
                        Text(uiStr(R.string.l_upd_failed, c.reason), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { checkAgain() }) { Text(uiStr(R.string.l_upd_check_again)) }
                    }
                    is AppUpdater.Check.Available -> {
                        val u = c.update
                        Text(uiStr(R.string.l_upd_available, u.version), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(String.format(Locale.US, "%s · %.1f MB", u.fileName, u.size / 1048576.0),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (u.notes.isNotBlank()) Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
                        ) {
                            val notesScroll = rememberScrollState()
                            Text(u.notes, Modifier.padding(12.dp).then(sequentialScrollChild(notesScroll)).verticalScroll(notesScroll),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = {
                            if (check !== c || AppUpdater.transfer != null) return@Button
                            AppUpdater.startDownload(context, u)
                        }, modifier = Modifier.fillMaxWidth()) { Text(uiStr(R.string.l_upd_download_install)) }
                    }
                }
                is Transfer.Downloading -> {
                    Text(uiStr(R.string.l_upd_downloading), fontWeight = FontWeight.SemiBold)
                    DownloadProgress(AppUpdater.DOWNLOAD_KEY)
                }
                is Transfer.Failed -> {
                    Text(uiStr(R.string.l_upd_download_failed), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { checkAgain() }) { Text(uiStr(R.string.l_upd_check_again)) }
                }
                is Transfer.Ready -> {
                    Text(uiStr(R.string.l_upd_ready), fontWeight = FontWeight.SemiBold)
                    if (!AppUpdater.canInstall(context)) {
                        Text(uiStr(R.string.l_upd_need_permission), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { AppUpdater.openInstallPermission(context) }) { Text(uiStr(R.string.l_upd_allow)) }
                    }
                    Button(onClick = {
                        if (AppUpdater.transfer === transfer) AppUpdater.install(context, transfer.apk)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(uiStr(R.string.l_upd_install))
                    }
                    OutlinedButton(onClick = { checkAgain() }) { Text(uiStr(R.string.l_upd_check_again)) }
                }
            }
        }
    }
}
