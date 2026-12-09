package com.winlator.cmod.ui.containers

import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.uiStr
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme

data class ContainerUiModel(
    val id: Int,
    val name: String,
    val wineVersion: String,
    val screenSize: String,
    /** A newer build of this container's Proton / Wine line, if one exists (Bannerlator-style). */
    val updateLabel: String? = null,
    val configurationValid: Boolean = true
)

interface ContainersCallbacks {
    fun onAdd()
    fun onRun(containerId: Int)
    fun onEdit(containerId: Int)
    fun onDuplicate(containerId: Int)
    fun onRemove(containerId: Int)
    fun onInfo(containerId: Int)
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

    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose {
            if (landscape && activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                activity?.setBottomNavigationVisible(true)
                activity?.setMainToolbarVisible(true)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (landscape) {
            LandscapeMainNavigation(
                activity = activity,
                selected = R.id.main_menu_containers,
                title = uiStr(R.string.l_ctr_containers)
            )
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
                        shape = RoundedCornerShape(18.dp),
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
                    ContainerCard(container, callbacks, compact = true)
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
    compact: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f))
    ) {
        Column {
            Row(
                modifier = Modifier.padding(
                    start = 14.dp,
                    top = if (compact) 10.dp else 14.dp,
                    end = 12.dp,
                    bottom = if (compact) 9.dp else 13.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                    shape = RoundedCornerShape(13.dp),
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
                    if (!container.configurationValid) {
                        Text(
                            uiStr(R.string.l_cs_container_config_unavailable),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    container.updateLabel?.takeIf { container.configurationValid }?.let { newer ->
                        Text(
                            uiStr(R.string.l_ctr_update_available_1_s_edit_to, newer),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (container.configurationValid) {
                    Surface(
                        onClick = { callbacks.onRun(container.id) },
                        modifier = Modifier.size(if (compact) 44.dp else 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.PlayArrow, uiStr(R.string.l_qm_run), modifier = Modifier.size(27.dp))
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp)) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.outlineVariant) {}
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = if (compact) 2.dp else 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (container.configurationValid) {
                    if (compact) {
                        IconButton(onClick = { callbacks.onEdit(container.id) }) { Icon(Icons.Outlined.Edit, uiStr(R.string.l_set_edit)) }
                        IconButton(onClick = { callbacks.onDuplicate(container.id) }) { Icon(Icons.Outlined.ContentCopy, uiStr(R.string.l_ctr_duplicate)) }
                    } else {
                        ContainerAction(Icons.Outlined.Edit, uiStr(R.string.l_set_edit), Modifier.weight(1f)) { callbacks.onEdit(container.id) }
                        ContainerAction(Icons.Outlined.ContentCopy, uiStr(R.string.l_ctr_duplicate), Modifier.weight(1f)) { callbacks.onDuplicate(container.id) }
                    }
                }
                if (compact) IconButton(onClick = { callbacks.onRemove(container.id) }) {
                    Icon(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ctr_remove))
                } else ContainerAction(Icons.Outlined.DeleteOutline, uiStr(R.string.l_ctr_remove), Modifier.weight(1f)) {
                    callbacks.onRemove(container.id)
                }
                if (container.configurationValid) IconButton(onClick = { callbacks.onInfo(container.id) }) {
                    Icon(Icons.Outlined.Info, uiStr(R.string.l_ctr_container_info))
                }
            }
        }
    }
}

@Composable
private fun ContainerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // Weighted, so a long label (Russian) shrinks with "…" instead of pushing the info button out.
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(9.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
