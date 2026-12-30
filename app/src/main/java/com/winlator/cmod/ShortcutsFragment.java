package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.R;
import static androidx.core.content.ContextCompat.getSystemService;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.documentfile.provider.DocumentFile;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.container.ShortcutAssets;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.ui.shortcut.ShortcutSettingsComposeDialog;
import com.winlator.cmod.ui.shortcut.ShortcutRenameEvent;
import com.winlator.cmod.core.ExeIconExtractor;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.store.GameMetadata;
import com.winlator.cmod.store.ShortcutArtwork;
import com.winlator.cmod.ui.library.LibraryCallbacks;
import com.winlator.cmod.ui.library.LibraryComposeBinding;
import com.winlator.cmod.ui.library.LibraryComposeController;
import com.winlator.cmod.ui.library.LibraryComposeHost;
import com.winlator.cmod.ui.library.LibraryItem;
import com.winlator.cmod.ui.theme.ThemeColors;
import com.winlator.cmod.ui.theme.WinlatorThemeManager;
import com.winlator.cmod.ui.theme.WinlatorThemeType;

import retrofit2.Callback;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class ShortcutsFragment extends Fragment {
    private static final String TAG = "ShortcutsFragment";
    private static final int MENU_VIEW_MODE = 1;
    private static final int MENU_SEARCH = 2;
    private static final int MENU_FILE_MANAGER = 3;
    private static final int MENU_MORE = 4;
    private static final int MENU_LOCK_ORIENTATION = 5;
    private static final int MENU_VERTICAL_MODE = 6;
    private static final int MENU_HORIZONTAL_MODE = 7;
    private static final int MENU_GROUP_LOCK = 8;
    private static final int MENU_GROUP_ORIENTATION_MODE = 9;
    private static final ExecutorService PINNED_SHORTCUT_UPDATES = Executors.newSingleThreadExecutor();

    private static final ExecutorService LIBRARY_READS = Executors.newSingleThreadExecutor();
    private Future<?> pendingRead;
    private int readGeneration;
    private SharedPreferences preferences;
    private LibraryComposeController libraryController;
    
    private boolean isGridView = false;
    private final ArrayList<Shortcut> allShortcuts = new ArrayList<>();
    private Map<String, GameMetadata.DisplayName> displayNames = Collections.emptyMap();
    private final Set<String> artworkRequests = Collections.synchronizedSet(new HashSet<>());
    private boolean skipNextResumeRefresh;

    private String recordForIconUpdate;
    private ActivityResultLauncher<String> iconPickerLauncher;
    private ActivityResultLauncher<String> coverPickerLauncher;
    private String recordForCover;
    private ActivityResultLauncher<String> contentPickerLauncher;
    private com.winlator.cmod.core.Callback<Uri> pendingContentPickerCallback;

    public static final int IMPORT_SHORTCUT = 1005;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);

        // FragmentResult is held by this shared manager until this fragment reaches STARTED.
        // Use the Fragment lifecycle (not the view lifecycle), since landscape navigation may
        // temporarily remove the library view while GameDetailFragment is on the back stack.
        getParentFragmentManager().setFragmentResultListener(
                ShortcutRenameEvent.REQUEST_KEY, this, (requestKey, result) -> {
                    String recordId = result.getString(ShortcutRenameEvent.RECORD_ID);
                    String newPath = result.getString(ShortcutRenameEvent.SHORTCUT_PATH);
                    if (recordId != null && !recordId.isEmpty()) onShortcutRenameResult(recordId, newPath);
                });

        recordForIconUpdate = savedInstanceState != null ? savedInstanceState.getString("recordForIconUpdate") : null;
        recordForCover = savedInstanceState != null ? savedInstanceState.getString("recordForCover") : null;
        iconPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            String recordId = recordForIconUpdate;
            recordForIconUpdate = null;
            if (uri == null) return;
            Shortcut shortcut = findCurrentRecord(recordId);
            if (shortcut != null) updateShortcutIcon(uri, shortcut);
        });
        coverPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            String recordId = recordForCover;
            recordForCover = null;
            if (uri == null) return;
            Shortcut shortcut = findCurrentRecord(recordId);
            if (shortcut != null) updateShortcutCover(uri, shortcut);
        });
        contentPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            com.winlator.cmod.core.Callback<Uri> cb = pendingContentPickerCallback;
            pendingContentPickerCallback = null;
            if (cb != null) cb.call(uri);
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("recordForCover", recordForCover);
        outState.putString("recordForIconUpdate", recordForIconUpdate);
    }

    public void pickContentArchive(com.winlator.cmod.core.Callback<Uri> callback) {
        pendingContentPickerCallback = callback;
        contentPickerLauncher.launch("*/*");
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        skipNextResumeRefresh = true;
        refreshLibraryAsync();
        if (getActivity() != null && ((AppCompatActivity) getActivity()).getSupportActionBar() != null) {
            ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.library);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (skipNextResumeRefresh) {
            skipNextResumeRefresh = false;
            return;
        }
        if (getView() != null) refreshLibraryAsync();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        preferences = PreferenceManager.getDefaultSharedPreferences(getContext());
        if (!preferences.getBoolean("enhanced_library_migrated", false)) {
            isGridView = false;
            preferences.edit()
                    .putBoolean("shortcuts_grid_view", false)
                    .putBoolean("enhanced_library_migrated", true)
                    .apply();
        } else {
            isGridView = preferences.getBoolean("shortcuts_grid_view", false);
        }

        LibraryComposeBinding binding = LibraryComposeHost.create(
                requireContext(),
                isGridView,
                new LibraryCallbacks() {
                    @Override
                    public void onOpen(@NonNull String shortcutPath) {
                        Shortcut shortcut = findShortcut(shortcutPath);
                        if (shortcut != null) openGameDetails(shortcut);
                    }

                    @Override
                    public void onRun(@NonNull String shortcutPath) {
                        Shortcut shortcut = findShortcut(shortcutPath);
                        if (shortcut != null) runFromShortcut(shortcut);
                    }

                    @Override
                    public void onGridViewChanged(boolean gridView) {
                        setGridView(gridView);
                    }

                    @Override
                    public void onAction(@NonNull String shortcutPath, @NonNull String action) {
                        Shortcut shortcut = findShortcut(shortcutPath);
                        if (shortcut != null) handleShortcutAction(shortcut, action);
                    }

                    @Override
                    public void onArtworkNeeded(@NonNull String shortcutPath, @NonNull String kind) {
                        Shortcut shortcut = findShortcut(shortcutPath);
                        if (shortcut != null) requestArtwork(shortcut, kind);
                    }
                }
        );
        libraryController = binding.getController();
        return binding.getView();
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);

        MenuItem viewItem = menu.add(0, MENU_VIEW_MODE, 0, isGridView ? UiStrings.get(R.string.l_sc_list_view) : UiStrings.get(R.string.l_sc_grid_view));
        viewMenuItem = viewItem;
        updateViewModeItem();
        viewItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem searchItem = menu.add(0, MENU_SEARCH, 1, UiStrings.get(R.string.l_sc_search));
        searchItem.setIcon(R.drawable.ui_ic_search);
        searchItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS | MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        installToolbarSearch(searchItem);

        // Adding games is the floating + button at the bottom of the library (as on the containers tab).

        // No ⋮ menu: its only items (orientation lock / modes) were removed from the library.
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == MENU_VIEW_MODE) {
            setGridView(!isGridView);
            return true;
        }
        if (item.getItemId() == MENU_FILE_MANAGER) {
            getParentFragmentManager().beginTransaction()
                    .setCustomAnimations(R.anim.push_enter, R.anim.push_exit, R.anim.pop_enter, R.anim.pop_exit)
                    .addToBackStack(null)
                    .replace(R.id.FLFragmentContainer, new FileManagerFragment())
                    .commit();
            return true;
        }
        MainActivity activity = (MainActivity) requireActivity();
        if (item.getItemId() == MENU_LOCK_ORIENTATION) {
            activity.toggleOrientationLock();
            return true;
        }
        if (item.getItemId() == MENU_VERTICAL_MODE) {
            activity.toggleVerticalMode();
            return true;
        }
        if (item.getItemId() == MENU_HORIZONTAL_MODE) {
            activity.toggleHorizontalMode();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private MenuItem toolbarSearchItem;
    private MenuItem viewMenuItem;

    private void installToolbarSearch(MenuItem item) {
        SearchView searchView = new SearchView(requireContext());
        searchView.setQueryHint(UiStrings.get(R.string.l_sc_search_games));
        searchView.setImeOptions(searchView.getImeOptions()
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                return onQueryTextChange(query);
            }

            @Override
            public boolean onQueryTextChange(String query) {
                if (libraryController != null) libraryController.setSearchText(query);
                return true;
            }
        });
        item.setActionView(searchView);
        toolbarSearchItem = item;
        if (libraryController != null) {
            // Defer the collapse when the close originated inside the toolbar's own listener.
            libraryController.setOnSearchClosed(() -> searchView.post(() -> {
                if (toolbarSearchItem == item && libraryController != null
                        && !libraryController.isSearchActive() && item.isActionViewExpanded()) {
                    item.collapseActionView();
                }
            }));
        }
        item.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            private Toolbar tintedToolbar;
            private Drawable originalCollapseIcon;

            @Override
            public boolean onMenuItemActionExpand(@NonNull MenuItem expanded) {
                if (libraryController == null) return false;
                libraryController.openSearch();
                if (WinlatorThemeManager.INSTANCE.currentTheme(requireContext()) == WinlatorThemeType.WHITE) {
                    tintLightSearch(searchView);
                    Toolbar toolbar = requireActivity().findViewById(R.id.Toolbar);
                    if (toolbar != null) {
                        Drawable originalIcon = toolbar.getCollapseIcon();
                        Drawable.ConstantState state = originalIcon == null ? null : originalIcon.getConstantState();
                        Drawable blackIcon = state == null ? AppCompatResources.getDrawable(requireContext(), R.drawable.ui_ic_back)
                                : state.newDrawable(getResources());
                        if (blackIcon != null) {
                            tintedToolbar = toolbar;
                            originalCollapseIcon = originalIcon;
                            blackIcon.mutate().setTint(Color.BLACK);
                            toolbar.setCollapseIcon(blackIcon);
                        }
                    }
                }
                return true;
            }

            @Override
            public boolean onMenuItemActionCollapse(@NonNull MenuItem collapsed) {
                // Keep the focused editor attached until the search controller permits collapse.
                if (closeActiveSearch()) return false;
                if (tintedToolbar != null) {
                    tintedToolbar.setCollapseIcon(originalCollapseIcon);
                    tintedToolbar = null;
                }
                searchView.setQuery("", false);
                searchView.clearFocus();
                return true;
            }
        });
    }

    private static void tintLightSearch(SearchView searchView) {
        EditText text = searchView.findViewById(androidx.appcompat.R.id.search_src_text);
        if (text != null) {
            text.setTextColor(Color.BLACK);
            text.setHintTextColor(0xFF424242);
        }
        int[] icons = { androidx.appcompat.R.id.search_button, androidx.appcompat.R.id.search_mag_icon,
                androidx.appcompat.R.id.search_close_btn, androidx.appcompat.R.id.search_go_btn,
                androidx.appcompat.R.id.search_voice_btn };
        for (int id : icons) {
            ImageView icon = searchView.findViewById(id);
            if (icon != null) icon.setColorFilter(Color.BLACK);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        if (config.orientation == Configuration.ORIENTATION_LANDSCAPE
                && toolbarSearchItem != null && toolbarSearchItem.isActionViewExpanded()) closeActiveSearch();
    }

    boolean handleLibraryBack() {
        return libraryController != null && (libraryController.closeMenu() || libraryController.closeSearch());
    }

    boolean closeActiveSearch() {
        return libraryController != null && libraryController.closeSearch();
    }

    void onLibrarySearchImeHidden() {
        if (libraryController != null) libraryController.onSearchImeHidden();
    }

    @Override
    public void onPause() {
        closeActiveSearch();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        cancelLibraryRead();
        if (libraryController != null) {
            libraryController.setOnSearchClosed(null);
            libraryController.disposeSearch();
        }
        if (toolbarSearchItem != null && toolbarSearchItem.isActionViewExpanded()) toolbarSearchItem.collapseActionView();
        toolbarSearchItem = null;
        viewMenuItem = null;
        libraryController = null;
        super.onDestroyView();
    }

    private void updateViewModeItem() {
        viewMenuItem.setTitle(UiStrings.get(isGridView ? R.string.l_sc_list_view : R.string.l_sc_grid_view));
        viewMenuItem.setIcon(isGridView ? R.drawable.ui_ic_list : R.drawable.ui_ic_view);
        if (viewMenuItem.getIcon() != null) viewMenuItem.getIcon().mutate().setTint(ThemeColors.onSurface(requireContext()));
    }

    private void setGridView(boolean gridView) {
        isGridView = gridView;
        preferences.edit().putBoolean("shortcuts_grid_view", isGridView).apply();
        if (libraryController != null) libraryController.setGridView(isGridView);
        // Update the existing action without rebuilding the toolbar.
        if (viewMenuItem != null) {
            updateViewModeItem();
        } else {
            requireActivity().invalidateOptionsMenu();
        }
    }

    private static final class LibrarySnapshot {
        final ArrayList<Shortcut> shortcuts;
        final Map<String, GameMetadata.DisplayName> names;
        final ArrayList<LibraryItem> items;

        LibrarySnapshot(Context context) {
            shortcuts = new ContainerManager(context).loadShortcuts();
            shortcuts.removeIf(shortcut -> shortcut == null || shortcut.file == null || shortcut.file.getName().isEmpty());
            Bitmap defaultIcon = null;
            for (Shortcut shortcut : shortcuts) {
                if (shortcut.icon == null) {
                    if (defaultIcon == null) defaultIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.icon_wine);
                    shortcut.icon = defaultIcon;
                }
            }
            Map<String, GameMetadata.DisplayName> resolved;
            try {
                resolved = GameMetadata.displayNames(context, shortcuts);
            } catch (RuntimeException e) {
                Log.e(TAG, "Could not resolve shortcut display names; using base titles", e);
                resolved = Collections.emptyMap();
            }
            names = resolved;
            items = buildLibraryItems(context, shortcuts, names);
        }
    }

    private void cancelLibraryRead() {
        readGeneration++;
        if (pendingRead != null) pendingRead.cancel(false);
        pendingRead = null;
    }

    private void refreshLibraryAsync() {
        cancelLibraryRead();
        int generation = readGeneration;
        Context app = requireContext().getApplicationContext();
        java.util.concurrent.Executor main = androidx.core.content.ContextCompat.getMainExecutor(app);
        pendingRead = LIBRARY_READS.submit(() -> {
            try {
                LibrarySnapshot snapshot = new LibrarySnapshot(app);
                main.execute(() -> {
                    if (readGeneration == generation && libraryController != null) applyLibrary(snapshot);
                });
            } catch (RuntimeException e) {
                Log.e(TAG, "Could not load library", e);
                main.execute(() -> {
                    if (readGeneration == generation && libraryController != null) libraryController.finishLoading();
                });
            }
        });
    }

    // Edits (in particular rename) look up the refreshed shortcut immediately.
    public void loadShortcutsList() {
        if (!isAdded()) return;
        cancelLibraryRead();
        applyLibrary(new LibrarySnapshot(requireContext().getApplicationContext()));
    }

    private void applyLibrary(LibrarySnapshot snapshot) {
        allShortcuts.clear();
        allShortcuts.addAll(snapshot.shortcuts);
        displayNames = snapshot.names;
        if (libraryController != null) libraryController.setItems(snapshot.items);
        refreshPinnedShortcutLabels();
    }

    /** Resolves the renamed record again, then refreshes the library and its existing Android pin. */
    private void onShortcutRenameResult(String recordId, String expectedPath) {
        if (libraryController != null) libraryController.setSelectedRecordId(recordId);
        skipNextResumeRefresh = !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
        loadShortcutsList();
        Shortcut shortcut = null;
        for (Shortcut candidate : allShortcuts) {
            if (recordId.equals(candidate.getRecordId())) {
                shortcut = candidate;
                break;
            }
        }
        if (shortcut == null || shortcut.file == null || !shortcut.file.isFile()) return;
        // The recordId is authoritative; a different current path is valid if a later rename
        // completed before this queued event was delivered.
        if (expectedPath != null && !expectedPath.equals(shortcut.file.getPath())) {
            android.util.Log.d(TAG, "Rename event path is stale; using current record path " + shortcut.file.getPath());
        }
    }

    private GameMetadata.DisplayName displayNameFor(Shortcut shortcut) {
        return displayNameFor(requireContext(), displayNames, shortcut);
    }

    private static GameMetadata.DisplayName displayNameFor(Context context,
            Map<String, GameMetadata.DisplayName> displayNames, Shortcut shortcut) {
        String recordId = shortcut.getRecordId();
        GameMetadata.DisplayName title = recordId == null ? null : displayNames.get(recordId);
        if (title != null && !title.getText().isEmpty()) return title;
        try {
            return GameMetadata.displayName(context, shortcut);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not resolve display name for shortcut " + shortcut.file, e);
            return new GameMetadata.DisplayName(shortcut.desktopName == null || shortcut.desktopName.isEmpty()
                    ? shortcut.name : shortcut.desktopName);
        }
    }

    private Shortcut findShortcut(String shortcutPath) {
        for (Shortcut shortcut : allShortcuts) {
            if (shortcut.file != null && shortcut.file.getPath().equals(shortcutPath)) return shortcut;
        }
        return null;
    }

    private Shortcut findCurrentRecord(String recordId) {
        if (recordId == null || recordId.isEmpty() || !isAdded()) return null;
        for (Shortcut shortcut : new ContainerManager(requireContext()).loadShortcuts()) {
            if (recordId.equals(shortcut.getRecordId())) return shortcut;
        }
        return null;
    }

    private static ArrayList<LibraryItem> buildLibraryItems(Context context, List<Shortcut> shortcuts,
            Map<String, GameMetadata.DisplayName> names) {
        ArrayList<LibraryItem> items = new ArrayList<>();
        for (Shortcut shortcut : shortcuts) {
            File cover = ShortcutArtwork.cached(context, shortcut, ShortcutArtwork.Kind.COVER);
            File banner = ShortcutArtwork.cached(context, shortcut, ShortcutArtwork.Kind.BANNER);
            File detailBanner = ShortcutArtwork.cached(context, shortcut, ShortcutArtwork.Kind.DETAIL_BANNER);
            File detailCapsule = ShortcutArtwork.cached(context, shortcut, ShortcutArtwork.Kind.DETAIL_CAPSULE);
            String iconPath = shortcut.iconFile != null ? shortcut.iconFile.getPath() : null;

            String recordId = shortcut.getRecordId();
            items.add(new LibraryItem(
                    shortcut.getLibraryUiId(),
                    recordId.isEmpty() ? null : recordId,
                    shortcut.file.getPath(),
                    shortcut.path,
                    displayNameFor(context, names, shortcut),
                    shortcut.container != null ? UiStrings.get(R.string.container) + " " + shortcut.container.id : "",
                    cover != null ? cover.getPath() : null,
                    banner != null ? banner.getPath() : null,
                    detailBanner != null ? detailBanner.getPath() : null,
                    detailCapsule != null ? detailCapsule.getPath() : null,
                    iconPath,
                    shortcut.icon,
                    "1".equals(shortcut.getExtra("favorite", "0")),
                    com.winlator.cmod.store.StoreOrigin.of(shortcut)
            ));
        }
        return items;
    }

    private void requestArtwork(Shortcut shortcut, String kind) {
        ShortcutArtwork.Kind type;
        switch (kind) {
            case "cover": type = ShortcutArtwork.Kind.COVER; break;
            case "detailBanner": type = ShortcutArtwork.Kind.DETAIL_BANNER; break;
            case "detailCapsule": type = ShortcutArtwork.Kind.DETAIL_CAPSULE; break;
            default: type = ShortcutArtwork.Kind.BANNER; break;
        }
        String requestKey = kind + ":" + shortcut.getLibraryUiId() + ":" + shortcut.path;
        if (!artworkRequests.add(requestKey)) return;
        ShortcutArtwork.request(requireContext(), shortcut, type, file -> {
            artworkRequests.remove(requestKey);
            if (!isAdded()) return;
            if (file != null) {
                Shortcut current = findShortcut(shortcut.file.getPath());
                if (libraryController != null && current != null
                        && current.getLibraryUiId().equals(shortcut.getLibraryUiId())
                        && java.util.Objects.equals(current.path, shortcut.path)) {
                    File ready = ShortcutArtwork.cached(requireContext(), current, type);
                    if (ready != null) libraryController.setArtwork(current.getLibraryUiId(), type, ready.getPath());
                }
            } else if (type == ShortcutArtwork.Kind.COVER) {
                File exe = com.winlator.cmod.core.GameFiles.executable(shortcut);
                File icon = ShortcutAssets.file(shortcut, ShortcutAssets.AUTO_ICON);
                if (exe != null && icon != null && shortcut.iconFile == null && !icon.exists()) {
                    if (!icon.getParentFile().isDirectory() && !icon.getParentFile().mkdirs()) return;
                    ExeIconExtractor.extractAsync(exe, icon, false, () -> {
                        if (getActivity() != null) getActivity().runOnUiThread(this::loadShortcutsList);
                    });
                }
            }
        });
    }

    private void openGameDetails(Shortcut shortcut) {
        closeActiveSearch();
        boolean landscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) {
            // Landscape screens draw their own chrome: the page replaces the library as before.
            getParentFragmentManager().beginTransaction()
                    .setCustomAnimations(R.anim.nav_enter, R.anim.nav_exit, R.anim.nav_enter, R.anim.nav_exit)
                    .addToBackStack(null)
                    .replace(R.id.FLFragmentContainer, new GameDetailFragment(shortcut.file.getPath(), shortcut.getRecordId()))
                    .commit();
            return;
        }
        // Portrait: the page is a layer over the library and its top bar (artwork up to the top),
        // sliding in from the right and back out the same way. The library underneath stays as
        // it is: nothing resizes or is rebuilt, so neither way through can jump or flash.
        getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(R.anim.push_enter, 0, 0, R.anim.pop_exit)
                .addToBackStack(null)
                .add(R.id.FLOverlayContainer, new GameDetailFragment(shortcut.file.getPath(), shortcut.getRecordId()))
                .commit();
    }

    private void showArtworkOptions(Context context, Shortcut shortcut) {
        ArrayList<CharSequence> choices = new ArrayList<>();
        choices.add(UiStrings.get(R.string.l_artwork_choose_cover));
        choices.add(UiStrings.get(R.string.l_artwork_choose_icon));
        String customPath = shortcut.getCustomCoverArtPath();
        if (customPath != null && !customPath.isEmpty()) {
            choices.add(UiStrings.get(R.string.l_lbl_automatic));
        }
        new androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(UiStrings.get(R.string.l_lib_artwork))
                .setItems(choices.toArray(new CharSequence[0]), (dialog, selected) -> {
                    if (selected == 0) {
                        recordForCover = shortcut.getRecordId();
                        coverPickerLauncher.launch("image/*");
                    } else if (selected == 1) {
                        recordForIconUpdate = shortcut.getRecordId();
                        iconPickerLauncher.launch("image/*");
                    } else {
                        shortcut.removeCustomCoverArt();
                        loadShortcutsList();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateShortcutCover(Uri uri, Shortcut shortcut) {
        Context context = requireContext();
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(input, null, options);
            }
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 3072) {
                options.inSampleSize *= 2;
            }
            options.inJustDecodeBounds = false;
            Bitmap cover;
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                cover = BitmapFactory.decodeStream(input, null, options);
            }
            if (cover != null && shortcut.saveCustomCoverArt(cover)) {
                loadShortcutsList();
                return;
            }
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Could not open cover image", e);
        }
        Toast.makeText(context, UiStrings.get(R.string.l_artwork_save_error), Toast.LENGTH_SHORT).show();
    }

    private void updateShortcutIcon(Uri sourceUri, Shortcut shortcut) {
        try (InputStream input = requireContext().getContentResolver().openInputStream(sourceUri)) {
            ShortcutAssets.saveUserIcon(shortcut, input);
            Toast.makeText(getContext(), UiStrings.get(R.string.l_sc_icon_updated), Toast.LENGTH_SHORT).show();
            loadShortcutsList();

        } catch (Exception e) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_sc_error_saving_icon), Toast.LENGTH_SHORT).show();
        }
    }

    
    private void runFromShortcut(Shortcut shortcut) {
        runFromShortcut(shortcut, false);
    }

    private void runFromShortcut(Shortcut shortcut, boolean asAdmin) {
        Activity activity = getActivity();
        if (activity == null) return;
        if (libraryController != null) {
            libraryController.setSelectedShortcutPath(shortcut.file.getPath());
        }
        if (!XrActivity.isEnabled(getContext())) {
            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", shortcut.container.id);
            intent.putExtra("shortcut_path", shortcut.file.getPath());
            intent.putExtra("shortcut_name", shortcut.name);
            intent.putExtra("disableXinput", shortcut.getExtra("disableXinput", "0"));
            intent.putExtra("native_rendering", shortcut.getRendererNative());
            if (asAdmin) intent.putExtra(com.winlator.cmod.session.AdminRun.EXTRA, true);
            activity.startActivity(intent);
        } else {
            XrActivity.openIntent(activity, shortcut.container.id, shortcut.file.getPath());
        }
    }

    private void handleShortcutAction(Shortcut shortcut, String action) {
        Context context = getContext();
        if (context == null) return;

        if (LibraryComposeHost.ACTION_FAVORITE.equals(action)) {
            boolean favorite = "1".equals(shortcut.getExtra("favorite", "0"));
            shortcut.putExtra("favorite", favorite ? "0" : "1");
            shortcut.saveData();
            loadShortcutsList();
        }
        else if (LibraryComposeHost.ACTION_SETTINGS.equals(action)) {
            ShortcutSettingsComposeDialog.show(this, shortcut,
                    renamed -> {
                        ShortcutRenameEvent.publish(this, renamed);
                        return kotlin.Unit.INSTANCE;
                    },
                    () -> {
                        loadShortcutsList();
                        return kotlin.Unit.INSTANCE;
                    });
        }
        else if (LibraryComposeHost.ACTION_ICON.equals(action)) {
            showArtworkOptions(context, shortcut);
        }
        else if (LibraryComposeHost.ACTION_RUN_ADMIN.equals(action)) {
            runFromShortcut(shortcut, true);
        }
        else if (LibraryComposeHost.ACTION_REMOVE.equals(action)) {
            com.winlator.cmod.store.ShortcutRemoval.ask(context, shortcut, () -> {
                disableShortcutOnScreen(context, shortcut);
                if (isAdded()) loadShortcutsList();
            });
        }
        else if (LibraryComposeHost.ACTION_CLONE.equals(action)) {
            ContainerManager containerManager = new ContainerManager(context);
            ArrayList<Container> containers = new ArrayList<>();
            for (Container container : containerManager.getContainers()) {
                if (container.id != shortcut.container.id) containers.add(container);
            }
            if (containers.isEmpty()) {
                Toast.makeText(context, UiStrings.get(R.string.l_sc_select_a_container), Toast.LENGTH_SHORT).show();
                return;
            }
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(UiStrings.get(R.string.l_sc_select_a_container));
            String[] containerNames = new String[containers.size()];
            for (int i = 0; i < containers.size(); i++) {
                containerNames[i] = containers.get(i).getName();
            }
            builder.setItems(containerNames, (dialog, which) -> {
                if (shortcut.cloneToContainer(containers.get(which))) {
                    Toast.makeText(context, UiStrings.get(R.string.l_sc_cloned_successfully), Toast.LENGTH_SHORT).show();
                    loadShortcutsList();
                }
            });
            builder.show();
        }
        else if (LibraryComposeHost.ACTION_HOME.equals(action)) {
            if (shortcut.getExtra("uuid").equals("")) shortcut.genUUID();
            addShortcutToScreen(shortcut);
        }
        else if (LibraryComposeHost.ACTION_EXPORT.equals(action)) {
            exportShortcut(shortcut);
        }
        else if (LibraryComposeHost.ACTION_PRESETS.equals(action)) {
            com.winlator.cmod.ui.presets.CommunityPresetsDialog.show(context, shortcut);
        }
    }

    private void exportShortcut(Shortcut shortcut) {
        SharedPreferences sharedPreferences =
                PreferenceManager.getDefaultSharedPreferences(getContext());
        String uriString = sharedPreferences.getString("shortcuts_export_path_uri", null);
        File shortcutsDir;

        if (uriString != null) {
            Uri folderUri = Uri.parse(uriString);
            DocumentFile pickedDir = DocumentFile.fromTreeUri(requireContext(), folderUri);
            if (pickedDir == null || !pickedDir.canWrite()) return;
            shortcutsDir = new File(FileUtils.getFilePathFromUri(requireContext(), folderUri));
        } else {
            shortcutsDir = new File(SettingsFragment.DEFAULT_SHORTCUT_EXPORT_PATH);
        }

        if (!shortcutsDir.exists() && !shortcutsDir.mkdirs()) return;
        File exportFile = new File(shortcutsDir, shortcut.file.getName());
        boolean containerIdFound = false;

        try {
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new FileReader(shortcut.file))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("container_id:")) {
                        lines.add("container_id:" + shortcut.container.id);
                        containerIdFound = true;
                    } else {
                        lines.add(line);
                    }
                }
            }
            if (!containerIdFound) lines.add("container_id:" + shortcut.container.id);
            try (FileWriter writer = new FileWriter(exportFile, false)) {
                for (String line : lines) writer.write(line + "\n");
                writer.flush();
            }
            Toast.makeText(getContext(), exportFile.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (IOException ignored) {}
    }

    private ShortcutInfo buildScreenShortCut(String shortLabel, String longLabel, int containerId, String shortcutPath, Icon icon, String uuid) {
        Intent intent = new Intent(getActivity(), XServerDisplayActivity.class);
        intent.setAction(Intent.ACTION_VIEW);
        intent.putExtra("container_id", containerId);
        intent.putExtra("shortcut_path", shortcutPath);
        return new ShortcutInfo.Builder(getActivity(), uuid)
                .setShortLabel(shortLabel)
                .setLongLabel(longLabel)
                .setIcon(icon)
                .setIntent(intent)
                .build();
    }

    private void addShortcutToScreen(Shortcut shortcut) {
        ShortcutManager shortcutManager = getSystemService(requireContext(), ShortcutManager.class);
        if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported()) {
            String uuid = shortcut.getExtra("uuid");
            if (uuid.isEmpty()) return;
            for (Shortcut candidate : allShortcuts) {
                if (candidate != shortcut && uuid.equalsIgnoreCase(candidate.getExtra("uuid"))) {
                    Toast.makeText(requireContext(), UiStrings.get(R.string.l_sc_pin_conflict), Toast.LENGTH_LONG).show();
                    return;
                }
            }
            Bitmap bmp = shortcut.icon;
            if (bmp == null) bmp = BitmapFactory.decodeResource(getResources(), R.drawable.icon_wine);
            
            String title = displayNameFor(shortcut).getText();
            shortcutManager.requestPinShortcut(buildScreenShortCut(title, title, shortcut.container.id,
                    shortcut.file.getPath(), Icon.createWithBitmap(bmp), shortcut.getExtra("uuid")), null);
        }
    }

    public static void disableShortcutOnScreen(Context context, Shortcut shortcut) {
        ShortcutManager shortcutManager = getSystemService(context, ShortcutManager.class);
        if (shortcutManager == null || shortcut == null || shortcut.file == null || shortcut.container == null) return;
        try {
            String uuid = shortcut.getExtra("uuid");
            for (ShortcutInfo pinned : shortcutManager.getPinnedShortcuts()) {
                if (!uuid.equals(pinned.getId())) continue;
                Intent intent = getPinnedLaunchIntent(pinned);
                if (intent == null || !intent.hasExtra("shortcut_path") || !intent.hasExtra("container_id")) continue;
                String pinnedPath = intent.getStringExtra("shortcut_path");
                if (pinnedPath == null || intent.getIntExtra("container_id", Integer.MIN_VALUE) != shortcut.container.id
                        || !sameFilePath(pinnedPath, shortcut.file)) continue;
                shortcutManager.disableShortcuts(Collections.singletonList(uuid),
                        context.getString(R.string.shortcut_not_available));
                break;
            }
        } catch (Exception e) {}
    }

    public void updateShortcutOnScreen(String shortLabel, String longLabel, int containerId, String shortcutPath, Icon icon, String uuid) {
        ShortcutManager shortcutManager = getSystemService(requireContext(), ShortcutManager.class);
        try {
            for (ShortcutInfo shortcutInfo : shortcutManager.getPinnedShortcuts()) {
                if (shortcutInfo.getId().equals(uuid)) {
                    shortcutManager.updateShortcuts(Collections.singletonList(
                            buildScreenShortCut(shortLabel, longLabel, containerId, shortcutPath, icon, uuid)));
                    break;
                }
            }
        } catch (Exception e) {}
    }

    private void refreshPinnedShortcutLabels() {
        Context context = getContext();
        if (context == null) return;
        ShortcutManager shortcutManager = getSystemService(context, ShortcutManager.class);
        if (shortcutManager == null) return;

        try {
            Map<String, List<Shortcut>> shortcutsByUuid = new HashMap<>();
            ArrayList<ShortcutInfo> updates = new ArrayList<>();
            for (Shortcut shortcut : allShortcuts) {
                String uuid = shortcut.getExtra("uuid");
                if (uuid != null && !uuid.isEmpty()) {
                    shortcutsByUuid.computeIfAbsent(uuid.toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(shortcut);
                }
            }

            for (ShortcutInfo pinned : shortcutManager.getPinnedShortcuts()) {
                List<Shortcut> candidates = shortcutsByUuid.get(pinned.getId().toLowerCase(Locale.ROOT));
                Shortcut shortcut = candidates == null ? null : resolvePinnedShortcutOwner(pinned, candidates);
                if (shortcut == null || shortcut.file == null || shortcut.container == null) continue;
                if (pinned.isImmutable()) {
                    Log.w(TAG, "Skipping immutable pinned shortcut " + pinned.getId());
                    continue;
                }
                String title = displayNameFor(shortcut).getText();
                CharSequence oldShortLabel = pinned.getShortLabel();
                CharSequence oldLongLabel = pinned.getLongLabel();
                if (oldShortLabel != null && title.contentEquals(oldShortLabel)
                        && oldLongLabel != null && title.contentEquals(oldLongLabel)) continue;

                try {
                    // A partial update preserves the existing launch intent and icon.
                    updates.add(new ShortcutInfo.Builder(context, pinned.getId())
                            .setShortLabel(title)
                            .setLongLabel(title)
                            .build());
                } catch (Exception e) {
                    // ShortcutManager can reject oversized labels, rate-limited updates, or
                    // launcher-specific state. One failed pin must not interrupt the library.
                    Log.w(TAG, "Could not refresh pinned shortcut " + pinned.getId(), e);
                }
            }
            if (!updates.isEmpty()) {
                PINNED_SHORTCUT_UPDATES.execute(() -> {
                    try {
                        if (!shortcutManager.updateShortcuts(updates)) {
                            Log.w(TAG, "ShortcutManager rate-limited pinned shortcut updates");
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Could not update pinned shortcut labels", e);
                    }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not enumerate pinned shortcuts", e);
        }
    }

    private static Shortcut resolvePinnedShortcutOwner(ShortcutInfo pinned, List<Shortcut> candidates) {
        Intent intent = getPinnedLaunchIntent(pinned);
        if (intent == null) return null;

        boolean hasPath = intent.hasExtra("shortcut_path");
        boolean hasContainerId = intent.hasExtra("container_id");
        if (!hasPath && !hasContainerId) return null;

        String pinnedPath = intent.getStringExtra("shortcut_path");
        int containerId = intent.getIntExtra("container_id", Integer.MIN_VALUE);
        if (hasContainerId && containerId == Integer.MIN_VALUE) return null;
        Shortcut owner = null;
        for (Shortcut candidate : candidates) {
            if (hasPath && !sameFilePath(pinnedPath, candidate.file)) continue;
            if (hasContainerId && (candidate.container == null || candidate.container.id != containerId)) continue;
            if (owner != null) return null;
            owner = candidate;
        }
        return owner;
    }

    private static Intent getPinnedLaunchIntent(ShortcutInfo pinned) {
        if (pinned == null) return null;
        Intent[] intents = pinned.getIntents();
        if (intents != null && intents.length > 0) return intents[intents.length - 1];
        return pinned.getIntent();
    }

    private static boolean sameFilePath(String path, File file) {
        if (path == null || file == null) return false;
        try {
            return new File(path).getCanonicalFile().equals(file.getCanonicalFile());
        } catch (IOException e) {
            return new File(path).getAbsoluteFile().toPath().normalize()
                    .equals(file.getAbsoluteFile().toPath().normalize());
        }
    }
}
