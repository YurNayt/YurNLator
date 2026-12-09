package com.winlator.cmod.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.winlator.cmod.MainActivity
import com.winlator.cmod.store.GameMetadata.DisplayName
import com.winlator.cmod.ui.LibraryToolbarActions
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class LibraryItem(
    val id: String,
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
    private val menuRecordId: MutableState<String?>,
    private val selectedShortcutPath: MutableState<String?>
) {
    private val statePreferences = context.getSharedPreferences("library_compose_state", Context.MODE_PRIVATE)
    private val selectedRecordId = mutableStateOf(statePreferences.getString("selected_shortcut_record_id", null))
    private val metadataGeneration = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun setItems(value: List<LibraryItem>) {
        val snapshot = value.toList()
        val currentPath = selectedShortcutPath.value
        val stableId = items.value.firstOrNull { it.shortcutPath == currentPath }?.id
            ?: selectedRecordId.value
        if (stableId != null) selectedRecordId.value = stableId
        items.value = snapshot
        menuRecordId.value?.let { recordId ->
            if (snapshot.none { it.id == recordId }) closeMenu()
        }
        val selected = stableId?.let { id -> snapshot.firstOrNull { it.id == id } }
            ?: snapshot.firstOrNull { it.shortcutPath == currentPath }
        if (selected != null) {
            selectedShortcutPath.value = selected.shortcutPath
            statePreferences.edit()
                .putString("selected_shortcut_record_id", selected.id)
                .putString("selected_shortcut_path", selected.shortcutPath)
                .apply()
        }
        val generation = metadataGeneration.incrementAndGet()
        Thread {
            val resolved = resolveLibraryEnvironmentLabels(context, snapshot)
            mainHandler.post {
                if (metadataGeneration.get() == generation) items.value = resolved
            }
        }.start()
    }

    fun setGridView(value: Boolean) { grid.value = value }
    fun openSearch() = search.open()
    fun closeSearch(): Boolean = search.close()

    fun closeMenu(): Boolean {
        if (menuRecordId.value == null) return false
        menuRecordId.value = null
        return true
    }

    fun isSearchActive(): Boolean = search.active
    fun setSearchText(text: String) {
        if (search.active) search.text = text
    }
    fun setOnSearchClosed(listener: Runnable?) { search.onClosed = listener }

    fun setSelectedShortcutPath(value: String?) {
        selectedShortcutPath.value = value
        val selected = value?.let { path -> items.value.firstOrNull { it.shortcutPath == path } }
        if (selected != null) selectedRecordId.value = selected.id
        statePreferences.edit().apply {
            if (value.isNullOrEmpty()) {
                remove("selected_shortcut_path")
                remove("selected_shortcut_record_id")
            } else {
                putString("selected_shortcut_path", value)
                selected?.let { putString("selected_shortcut_record_id", it.id) }
            }
        }.apply()
    }

    fun setSelectedRecordId(value: String?) {
        selectedRecordId.value = value
        val selected = value?.let { id -> items.value.firstOrNull { it.id == id } }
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
        val search = LibrarySearchState()
        val menuRecordId = mutableStateOf<String?>(null)
        val selectedShortcutPath = mutableStateOf(
            context.getSharedPreferences("library_compose_state", Context.MODE_PRIVATE)
                .getString("selected_shortcut_path", null)
        )
        val controller = LibraryComposeController(
            context.applicationContext,
            items,
            grid,
            search,
            menuRecordId,
            selectedShortcutPath
        )
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    BackHandler(enabled = search.active) { search.close() }
                    if (activity != null && search.active) LibrarySearchWindow(activity, search)
                    LibraryRootWithoutEmptyDescription(
                        items.value,
                        grid.value,
                        search,
                        selectedShortcutPath,
                        callbacks,
                        onMenuOpen = { menuRecordId.value = it.id }
                    )
                    menuRecordId.value?.let { recordId ->
                        items.value.firstOrNull { it.id == recordId }?.let { item ->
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
