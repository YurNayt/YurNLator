package com.winlator.cmod.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.winlator.cmod.MainActivity
import com.winlator.cmod.store.GameMetadata.DisplayName
import com.winlator.cmod.store.ShortcutArtwork
import com.winlator.cmod.ui.LibraryToolbarActions
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class LibraryItem @JvmOverloads constructor(
    val id: String,
    val recordId: String?,
    val shortcutPath: String,
    val executablePath: String,
    val displayName: DisplayName,
    val containerName: String,
    val coverPath: String?,
    val bannerPath: String?,
    val detailBannerPath: String?,
    val detailCapsulePath: String?,
    val iconPath: String?,
    val fallbackIcon: Bitmap?,
    val favorite: Boolean,
    /** "steam", "epic" or "" (StoreOrigin). */
    val store: String = ""
) {
    val name: String get() = displayName.text
}

@Stable
interface LibraryCallbacks {
    fun onOpen(shortcutPath: String)
    fun onRun(shortcutPath: String)
    fun onGridViewChanged(gridView: Boolean)
    fun onAction(shortcutPath: String, action: String)
    fun onArtworkNeeded(shortcutPath: String, kind: String)
}

class LibraryComposeController internal constructor(
    private val context: Context,
    private val items: MutableState<List<LibraryItem>>,
    private val grid: MutableState<Boolean>,
    private val search: LibrarySearchState,
    private val menuItemId: MutableState<String?>,
    private val selectedShortcutPath: MutableState<String?>
) {
    private val statePreferences = context.getSharedPreferences("library_compose_state", Context.MODE_PRIVATE)
    private val selectedRecordId = mutableStateOf(statePreferences.getString("selected_shortcut_record_id", null))
    private val metadataGeneration = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    internal val loading = mutableStateOf(true)

    fun finishLoading() { loading.value = false }

    fun setItems(value: List<LibraryItem>) {
        finishLoading()
        val snapshot = value.toList()
        val currentPath = selectedShortcutPath.value
        val previous = items.value.firstOrNull { it.shortcutPath == currentPath }
        val stableId = selectedRecordId.value ?: previous?.recordId
        items.value = snapshot
        menuItemId.value?.let { itemId ->
            if (snapshot.none { it.id == itemId }) closeMenu()
        }
        if (previous != null && previous.recordId == null) {
            selectedShortcutPath.value = snapshot.firstOrNull { it.id == previous.id }?.shortcutPath
        } else if (stableId != null) {
            val selected = snapshot.firstOrNull { it.recordId == stableId }
            if (selected != null) setSelectedRecordId(stableId)
            else selectedShortcutPath.value = null
        } else {
            // Older versions saved only the .desktop path. Migrate it once to a record ID.
            val selected = snapshot.firstOrNull { it.recordId != null && it.shortcutPath == currentPath }
            if (selected != null) setSelectedRecordId(selected.recordId)
            else if (snapshot.any { it.recordId == null && it.shortcutPath == currentPath }) selectedShortcutPath.value = null
        }
        val generation = metadataGeneration.incrementAndGet()
        Thread {
            val resolved = resolveLibraryEnvironmentLabels(context, snapshot)
            mainHandler.post {
                // A download can finish while labels are being resolved. Keep the newer artwork.
                if (metadataGeneration.get() == generation) {
                    items.value = items.value.mapIndexed { index, item ->
                        val label = resolved[index]
                        item.copy(containerName = label.containerName)
                    }
                }
            }
        }.start()
    }

    fun setArtwork(id: String, kind: ShortcutArtwork.Kind, path: String) {
        items.value = items.value.map { item ->
            if (item.id != id) item else when (kind) {
                ShortcutArtwork.Kind.COVER -> item.copy(coverPath = path)
                ShortcutArtwork.Kind.BANNER -> item.copy(bannerPath = path)
                ShortcutArtwork.Kind.DETAIL_BANNER -> item.copy(detailBannerPath = path)
                ShortcutArtwork.Kind.DETAIL_CAPSULE -> item.copy(detailCapsulePath = path)
            }
        }
    }

    fun setGridView(value: Boolean) { grid.value = value }
    fun openSearch() = search.open()
    fun closeSearch(): Boolean = search.close()
    fun onSearchImeHidden() = search.onImeHidden()
    fun disposeSearch() = search.dispose()

    fun closeMenu(): Boolean {
        if (menuItemId.value == null) return false
        menuItemId.value = null
        return true
    }

    fun isSearchActive(): Boolean = search.active
    fun setSearchText(text: String) {
        if (search.active) search.text = text
    }
    fun setOnSearchClosed(listener: Runnable?) { search.onClosed = listener }

    internal val selectedItemId: String?
        get() {
            val current = items.value.firstOrNull { it.shortcutPath == selectedShortcutPath.value }
            if (current != null && current.recordId == null) return current.id
            return selectedRecordId.value ?: current?.id
        }

    internal fun selectCarouselItem(itemId: String) {
        val item = items.value.firstOrNull { it.id == itemId } ?: return
        if (item.recordId != null) setSelectedRecordId(item.recordId)
        else selectedShortcutPath.value = item.shortcutPath
    }

    fun setSelectedShortcutPath(value: String?) {
        selectedShortcutPath.value = value
        val selected = value?.let { path -> items.value.firstOrNull { it.shortcutPath == path } }
        if (selected != null && selected.recordId == null) return
        if (selected != null) selectedRecordId.value = selected.recordId
        if (value.isNullOrEmpty()) selectedRecordId.value = null
        statePreferences.edit().apply {
            if (value.isNullOrEmpty()) {
                remove("selected_shortcut_path")
                remove("selected_shortcut_record_id")
            } else {
                putString("selected_shortcut_path", value)
                selected?.recordId?.let { putString("selected_shortcut_record_id", it) }
            }
        }.apply()
    }

    fun setSelectedRecordId(value: String?) {
        if (value != null && value.isBlank()) return
        selectedRecordId.value = value
        val selected = value?.let { id -> items.value.firstOrNull { it.recordId == id } }
        selectedShortcutPath.value = selected?.shortcutPath
        statePreferences.edit().apply {
            if (value.isNullOrEmpty()) {
                remove("selected_shortcut_record_id")
                remove("selected_shortcut_path")
            } else {
                putString("selected_shortcut_record_id", value)
                if (selected != null) putString("selected_shortcut_path", selected.shortcutPath)
            }
        }.apply()
    }
}

class LibraryComposeBinding internal constructor(
    val view: ComposeView,
    val controller: LibraryComposeController
)

object LibraryComposeHost {
    const val ACTION_SETTINGS = "settings"
    const val ACTION_ICON = "icon"
    const val ACTION_CLONE = "clone"
    const val ACTION_HOME = "home"
    const val ACTION_EXPORT = "export"
    const val ACTION_REMOVE = "remove"
    const val ACTION_FAVORITE = "favorite"
    const val ACTION_PRESETS = "presets"
    const val ACTION_RUN_ADMIN = "run_admin"

    @JvmStatic
    fun create(
        context: Context,
        initialGridView: Boolean,
        callbacks: LibraryCallbacks
    ): LibraryComposeBinding {
        val activity = context as? MainActivity
        applyAppFullscreen(activity)
        activity?.let(LibraryToolbarActions::install)

        val items = mutableStateOf<List<LibraryItem>>(emptyList())
        val grid = mutableStateOf(initialGridView)
        val search = LibrarySearchState(activity)
        val menuItemId = mutableStateOf<String?>(null)
        val selectedShortcutPath = mutableStateOf(
            context.getSharedPreferences("library_compose_state", Context.MODE_PRIVATE)
                .getString("selected_shortcut_path", null)
        )
        val controller = LibraryComposeController(
            context.applicationContext,
            items,
            grid,
            search,
            menuItemId,
            selectedShortcutPath
        )
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    BackHandler(enabled = search.active) { search.close() }
                    if (activity != null && search.active) LibrarySearchWindow(search)
                    val appliedBottomPx = activity?.librarySystemBottomInset?.collectAsState()?.value ?: 0
                    val appliedBottom = with(LocalDensity.current) { appliedBottomPx.toDp() }
                    Box(
                        Modifier.fillMaxSize()
                            .consumeWindowInsets(PaddingValues(bottom = appliedBottom))
                            .imePadding()
                    ) {
                        if (controller.loading.value) {
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.align(androidx.compose.ui.Alignment.Center)
                            )
                        } else LibraryRootWithoutEmptyDescription(
                            items.value,
                            grid.value,
                            search,
                            controller.selectedItemId,
                            callbacks,
                            onCarouselSelection = controller::selectCarouselItem,
                            onMenuOpen = { menuItemId.value = it.id }
                        )
                    }
                    menuItemId.value?.let { itemId ->
                        items.value.firstOrNull { it.id == itemId }?.let { item ->
                            LibraryItemMenuCompat(item, callbacks) { controller.closeMenu() }
                        }
                    }
                }
            }
        }
        return LibraryComposeBinding(view, controller)
    }
}

internal enum class LibraryFilter { All, Favorites, Recent, Steam, Epic }
