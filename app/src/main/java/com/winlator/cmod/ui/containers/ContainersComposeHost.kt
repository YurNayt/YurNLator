package com.winlator.cmod.ui.containers

import com.winlator.cmod.ui.theme.ActionIconSurface
import com.winlator.cmod.ui.theme.ThemedTextButton
import androidx.compose.foundation.lazy.grid.items as gridItems
import com.winlator.cmod.ui.components.SettingsPageHeading
import com.winlator.cmod.ui.components.TabHeading
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.uiStr
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.CloudDownload
import com.winlator.cmod.ui.theme.ThemedFloatingActionButton as FloatingActionButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme

data class ContainerUiModel(
    val id: Int,
    val name: String,
    val wineVersion: String,
    val screenSize: String,
    /** A newer build of this container's Proton / Wine line, if one exists (Bannerlator-style). */
    val updateLabel: String? = null,
    val updateRuntimeId: String? = null,
    val updatingRuntime: Boolean = false,
    val configurationValid: Boolean = true
)

interface ContainersCallbacks {
    fun onAdd()
    fun onRun(containerId: Int)
    fun onEdit(containerId: Int)
    fun onDuplicate(containerId: Int)
    fun onRecover(containerId: Int)
    fun onRemove(containerId: Int)
    fun onInfo(containerId: Int)
    fun onUpdateWine(containerId: Int, runtimeId: String)
}

class ContainersComposeHost(
    private val context: Context,
    private val callbacks: ContainersCallbacks
) {
    private val containers = mutableStateOf<List<ContainerUiModel>>(emptyList())

    fun createView(): ComposeView {
        applyAppFullscreen(context as? MainActivity)
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    ContainersScreen(containers.value, callbacks)
                }
            }
        }
    }

    fun submitList(value: List<ContainerUiModel>) {
        containers.value = value.toList()
    }
}

@Composable
private fun ContainersScreen(
    containers: List<ContainerUiModel>,
    callbacks: ContainersCallbacks
) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = LocalContext.current as? MainActivity

    if (landscape) KeepLandscapeChromeHidden(activity)

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            val title = uiStr(R.string.l_ctr_containers)
            if (activity != null && !activity.areContainersTabsVisible()) {
                androidx.activity.compose.BackHandler { activity.leaveSubScreen() }
                SettingsPageHeading(title) { activity.leaveSubScreen() }
            } else TabHeading(title)
        }
        if (containers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        modifier = Modifier.size(if (landscape) 62.dp else 76.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Dns, null, modifier = Modifier.size(if (landscape) 30.dp else 38.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(uiStr(R.string.l_ctr_no_containers_yet), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        uiStr(R.string.l_ctr_create_a_container_to_prepare_your),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (landscape) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(460.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 88.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                gridItems(items = containers, key = { it.id }) { container ->
                    BoxWithConstraints {
                        // Reserve four 48 dp targets and six gaps in the padded action row.
                        val updateMaxWidth = maxWidth - 28.dp - 48.dp * 4 - 12.dp * 6
                        ContainerCard(container, callbacks, compact = true, updateMaxWidth = updateMaxWidth)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 88.dp + bottomNavigationContentInset()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items = containers, key = { it.id }) { container ->
                    ContainerCard(container, callbacks, compact = false)
                }
            }
        }
    }
    // Adding a container is a floating button in both orientations (as in the library).
    run {
        FloatingActionButton(
            onClick = callbacks::onAdd,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = bottomNavigationContentInset()).padding(18.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) { Icon(Icons.Outlined.Add, uiStr(R.string.l_ctr_add_container)) }
    }
    }
}

@Composable
private fun ContainerCard(
    container: ContainerUiModel,
    callbacks: ContainersCallbacks,
    compact: Boolean,
    updateMaxWidth: Dp = 0.dp
) {
    val inlineUpdate = updateMaxWidth >= 120.dp
    Surface(
        modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        border = appearanceBorder(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f)))
    ) {
        Column {
            val updateLabel = container.updateLabel?.takeIf { container.configurationValid }
            Row(
                modifier = Modifier.padding(
                    start = 14.dp,
                    top = if (compact) 10.dp else 14.dp,
                    end = 12.dp,
                    bottom = if (updateLabel != null && !inlineUpdate) 8.dp else if (compact) 9.dp else 13.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Dns, null, modifier = Modifier.size(if (compact) 25.dp else 30.dp))
                    }
                }
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        container.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (container.configurationValid) {
                        if (!compact) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Windows 10, 64-bit",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            container.wineVersion + "  •  " + container.screenSize,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            uiStr(R.string.l_cs_container_config_unavailable),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                if (container.configurationValid) {
                    ActionIconSurface(
                        onClick = { callbacks.onRun(container.id) },
                        size = if (compact) 44.dp else 48.dp,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Outlined.PlayArrow, uiStr(R.string.l_qm_run), modifier = Modifier.size(27.dp))
                    }
                }
            }

            if (!inlineUpdate) updateLabel?.let { newer ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(uiStr(R.string.l_ctr_update_available_1_s, newer), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary)
                    val runtimeId = container.updateRuntimeId
                    if (runtimeId != null) IconButton(
                        onClick = { callbacks.onUpdateWine(container.id, runtimeId) },
                        enabled = !container.updatingRuntime,
                        modifier = Modifier.size(36.dp)
                    ) {
                        if (container.updatingRuntime) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.CloudDownload, uiStr(R.string.l_ctr_update_available_1_s, newer),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp)) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.outlineVariant) {}
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (compact) 12.dp else 4.dp)
                    .then(if (inlineUpdate) Modifier.height(48.dp) else Modifier),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Keep the action row the same height when the catalog delivers an update.
                if (inlineUpdate && updateLabel != null && container.updateRuntimeId != null) {
                    ThemedTextButton(
                        onClick = { callbacks.onUpdateWine(container.id, container.updateRuntimeId) },
                        enabled = !container.updatingRuntime,
                        modifier = Modifier.widthIn(max = updateMaxWidth),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        if (container.updatingRuntime) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.CloudDownload, uiStr(R.string.l_rt_update), Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(updateLabel, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (container.configurationValid) {
                    ContainerIconAction(Icons.Outlined.Edit, uiStr(R.string.l_set_edit)) { callbacks.onEdit(container.id) }
                    ContainerIconAction(Icons.Outlined.ContentCopy, uiStr(R.string.l_ctr_duplicate)) { callbacks.onDuplicate(container.id) }
                } else {
                    ThemedTextButton(onClick = { callbacks.onRecover(container.id) }) {
                        Text(uiStr(R.string.l_sv_restore))
                    }
                }
                ContainerIconAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ctr_remove)) { callbacks.onRemove(container.id) }
                if (container.configurationValid) {
                    ContainerIconAction(Icons.Outlined.Info, uiStr(R.string.l_ctr_container_info)) { callbacks.onInfo(container.id) }
                }
            }
        }
    }
}

@Composable
private fun ContainerIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    ActionIconSurface(
        onClick = onClick, size = 40.dp, contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Icon(icon, label, modifier = Modifier.size(22.dp))
    }
}
