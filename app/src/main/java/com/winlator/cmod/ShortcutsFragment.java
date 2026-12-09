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
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.documentfile.provider.DocumentFile;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.bigpicture.steamgrid.SteamGridDBApi;
import com.winlator.cmod.bigpicture.steamgrid.SteamGridGridsResponse;
import com.winlator.cmod.bigpicture.steamgrid.SteamGridGridsResponseDeserializer;
import com.winlator.cmod.bigpicture.steamgrid.SteamGridSearchResponse;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.ui.shortcut.ShortcutSettingsComposeDialog;
import com.winlator.cmod.ui.shortcut.ShortcutRenameEvent;
import com.winlator.cmod.core.ExeIconExtractor;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GameTitleGuess;
import com.winlator.cmod.ui.library.LibraryCallbacks;
import com.winlator.cmod.ui.library.LibraryComposeBinding;
import com.winlator.cmod.ui.library.LibraryComposeController;
import com.winlator.cmod.ui.library.LibraryComposeHost;
import com.winlator.cmod.ui.library.LibraryItem;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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
    private static final String STEAMGRID_BASE_URL = "https://www.steamgriddb.com/api/v2/";
    private static String STEAMGRID_API_KEY = "0324c52513634547a7b32d6d323635d0";
    private static final ExecutorService PINNED_SHORTCUT_UPDATES = Executors.newSingleThreadExecutor();

    private ContainerManager manager;
    private SharedPreferences preferences;
    private LibraryComposeController libraryController;
    
    private boolean isGridView = false;
    private final ArrayList<Shortcut> allShortcuts = new ArrayList<>();
    private Map<String, String> displayNames = Collections.emptyMap();
    private final Set<String> artworkRequests = Collections.synchronizedSet(new HashSet<>());
    private boolean skipNextResumeRefresh;

    private Shortcut shortcutForIconUpdate;
    private ActivityResultLauncher<String> iconPickerLauncher;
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

        iconPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null && shortcutForIconUpdate != null) {
                updateShortcutIcon(uri, shortcutForIconUpdate);
            }
        });
        contentPickerLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            com.winlator.cmod.core.Callback<Uri> cb = pendingContentPickerCallback;
            pendingContentPickerCallback = null;
            if (cb != null) cb.call(uri);
        });
    }

    public void pickContentArchive(com.winlator.cmod.core.Callback<Uri> callback) {
        pendingContentPickerCallback = callback;
        contentPickerLauncher.launch("*/*");
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        manager = new ContainerManager(getContext());
        skipNextResumeRefresh = true;
        loadShortcutsList();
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
        if (manager != null && getView() != null) loadShortcutsList();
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
        viewItem.setIcon(R.drawable.ui_ic_view);
        viewItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem searchItem = menu.add(0, MENU_SEARCH, 1, UiStrings.get(R.string.l_sc_search));
        searchItem.setIcon(R.drawable.ui_ic_search);
        searchItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS |
                MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        SearchView searchView = new SearchView(requireContext());
        searchView.setQueryHint(UiStrings.get(R.string.l_sc_search_games));
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                if (libraryController != null) libraryController.setSearchQuery(query);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String query) {
                if (libraryController != null) libraryController.setSearchQuery(query);
                return true;
            }
        });
        searchItem.setActionView(searchView);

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

    /** The grid / list item of the top bar (its title says what a tap switches to). */
    private MenuItem viewMenuItem;

    private void setGridView(boolean gridView) {
        isGridView = gridView;
        preferences.edit().putBoolean("shortcuts_grid_view", isGridView).apply();
        if (libraryController != null) libraryController.setGridView(isGridView);
        // Only the item's title changes: rebuilding the whole menu (invalidateOptionsMenu) showed
        // the top bar's buttons in another order for a moment.
        if (viewMenuItem != null) {
            viewMenuItem.setTitle(isGridView ? UiStrings.get(R.string.l_sc_list_view) : UiStrings.get(R.string.l_sc_grid_view));
        } else {
            requireActivity().invalidateOptionsMenu();
        }
    }

    private void fetchCoverFromSteamGrid(Shortcut shortcut, File destFile,
                                          Runnable onSuccess, Runnable onFail) {
        fetchArtworkFromSteamGrid(shortcut, destFile, "600x900", onSuccess, onFail);
    }

    private void fetchBannerFromSteamGrid(Shortcut shortcut, File destFile,
                                           Runnable onSuccess, Runnable onFail) {
        fetchArtworkFromSteamGrid(shortcut, destFile, "460x215", onSuccess, onFail);
    }

    private void fetchArtworkFromSteamGrid(Shortcut shortcut, File destFile, String dimensions,
                                            Runnable onSuccess, Runnable onFail) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        if (prefs.getBoolean("enable_custom_api_key", false)) {
            String custom = prefs.getString("custom_api_key", "");
            if (custom != null && !custom.isEmpty()) STEAMGRID_API_KEY = custom;
        }
        if (STEAMGRID_API_KEY.isEmpty()) {
            if (onFail != null) onFail.run();
            return;
        }

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(STEAMGRID_BASE_URL)
                .client(new OkHttpClient())
                .addConverterFactory(GsonConverterFactory.create())
                .build();

        SteamGridDBApi api = retrofit.create(SteamGridDBApi.class);
        // The exe name alone misleads ("speed2.exe" -> Speedball 2): try the exe's product name and
        // the game folder first, and accept a result only if its name really matches.
        Executors.newSingleThreadExecutor().execute(() -> {
            String key = shortcut.file.getPath();
            Integer known = matchedGameIds.get(key);
            if (known != null) {
                fetchSteamGridArtwork(known, destFile, dimensions, onSuccess, onFail);
                return;
            }
            File exe = resolveExeFile(shortcut);
            boolean answered = false;
            for (String query : GameTitleGuess.candidates(shortcut.name, exe)) {
                try {
                    Response<SteamGridSearchResponse> response = api.searchGame("Bearer " + STEAMGRID_API_KEY, query).execute();
                    if (!response.isSuccessful() || response.body() == null) continue;
                    answered = true;
                    List<SteamGridSearchResponse.GameData> data = response.body().data;
                    if (data == null || data.isEmpty()) continue;
                    ArrayList<String> names = new ArrayList<>();
                    for (SteamGridSearchResponse.GameData d : data) names.add(d.name != null ? d.name : "");
                    int best = GameTitleGuess.best(query, names);
                    if (best < 0) continue;
                    Log.d(TAG, "SteamGridDB: '" + query + "' -> " + names.get(best));
                    matchedGameIds.put(key, data.get(best).id);
                    fetchSteamGridArtwork(data.get(best).id, destFile, dimensions, onSuccess, onFail);
                    return;
                } catch (Exception e) {
                    Log.e(TAG, "SteamGridDB search failed: " + e.getMessage());
                }
            }
            // Searched and nothing fits: remember that, so the library doesn't ask again every time.
            if (answered) {
                destFile.delete(); // an old cover from the exe-name search may be of another game
                markArtworkChecked(destFile, "");
            }
            if (onFail != null) onFail.run();
        });
    }

    private final java.util.Map<String, Integer> matchedGameIds = new java.util.concurrent.ConcurrentHashMap<>();

    /** Cover / banner files fetched with the title matching above carry a ".match" marker. */
    private static File artworkMarker(File artwork) {
        return new File(artwork.getPath() + ".match");
    }

    private static void markArtworkChecked(File artwork, String title) {
        try { FileUtils.writeString(artworkMarker(artwork), title); } catch (Exception ignored) {}
    }

    private static boolean artworkChecked(File artwork) {
        return artworkMarker(artwork).isFile();
    }

    private void fetchSteamGridArtwork(int gameId, File destFile, String dimensions,
                                        Runnable onSuccess, Runnable onFail) {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(SteamGridGridsResponse.class,
                        new SteamGridGridsResponseDeserializer())
                .create();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(STEAMGRID_BASE_URL)
                .client(new OkHttpClient())
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();

        SteamGridDBApi api = retrofit.create(SteamGridDBApi.class);
        api.getGridsByGameId("Bearer " + STEAMGRID_API_KEY, gameId,
                "alternate", dimensions, "static")
                .enqueue(new Callback<SteamGridGridsResponse>() {
                    @Override
                    public void onResponse(Call<SteamGridGridsResponse> call,
                                           Response<SteamGridGridsResponse> response) {
                        if (response.isSuccessful() && response.body() != null
                                && response.body().data != null
                                && !response.body().data.isEmpty()) {
                            downloadAndSaveCover(response.body().data.get(0).url,
                                    destFile, onSuccess, onFail);
                        } else if (onFail != null) {
                            onFail.run();
                        }
                    }

                    @Override
                    public void onFailure(Call<SteamGridGridsResponse> call, Throwable error) {
                        Log.e(TAG, "SteamGridDB artwork failed: " + error.getMessage());
                        if (onFail != null) onFail.run();
                    }
                });
    }

    private void downloadAndSaveCover(String url, File destFile,
                                       Runnable onSuccess, Runnable onFail) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.connect();
                Bitmap bmp = BitmapFactory.decodeStream(conn.getInputStream());
                if (bmp == null) { if (onFail != null) onFail.run(); return; }

                if (destFile.getParentFile() != null) destFile.getParentFile().mkdirs();

                try (FileOutputStream fos = new FileOutputStream(destFile)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
                bmp.recycle();
                markArtworkChecked(destFile, url);
                Log.d(TAG, "SteamGridDB artwork saved: " + destFile.getAbsolutePath());
                if (onSuccess != null) onSuccess.run();
            } catch (Exception e) {
                Log.e(TAG, "Falha ao baixar cover do SteamGridDB: " + e.getMessage());
                if (onFail != null) onFail.run();
            }
        });
    }

    private File getImagesDir(boolean isCover) {
        File targetDir = new File(Environment.getExternalStorageDirectory(), isCover ? "YurNLator/covers" : "YurNLator/icons");
        if (!targetDir.exists()) targetDir.mkdirs();
        
        File nomedia = new File(targetDir, ".nomedia");
        if (!nomedia.exists()) {
            try { nomedia.createNewFile(); } catch (IOException e) {}
        }
        return targetDir;
    }

    private File getBannerDir() {
        File targetDir = new File(Environment.getExternalStorageDirectory(), "YurNLator/banners");
        if (!targetDir.exists()) targetDir.mkdirs();
        File nomedia = new File(targetDir, ".nomedia");
        if (!nomedia.exists()) {
            try { nomedia.createNewFile(); } catch (IOException ignored) {}
        }
        return targetDir;
    }

    public void loadShortcutsList() {
        ArrayList<Shortcut> shortcuts = manager.loadShortcuts();
        allShortcuts.clear();
        if (shortcuts != null) {
            shortcuts.removeIf(shortcut -> shortcut == null || shortcut.file == null || shortcut.file.getName().isEmpty());
            Bitmap defaultIcon = BitmapFactory.decodeResource(getResources(), R.drawable.icon_wine);
            for (Shortcut shortcut : shortcuts) {
                if (shortcut.icon == null) shortcut.icon = defaultIcon;
            }
            allShortcuts.addAll(shortcuts);
        }
        try {
            displayNames = com.winlator.cmod.store.GameMetadata.displayNames(requireContext(), allShortcuts);
        } catch (RuntimeException e) {
            // A malformed or not-yet-migrated recordId must not block the library from loading.
            Log.e(TAG, "Could not resolve shortcut display names; using base titles", e);
            displayNames = Collections.emptyMap();
        }
        refreshPinnedShortcutLabels();
        publishLibraryItems();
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

    private String displayNameFor(Shortcut shortcut) {
        String recordId = shortcut.getRecordId();
        String title = recordId == null ? null : displayNames.get(recordId);
        if (title != null && !title.isEmpty()) return title;
        try {
            return com.winlator.cmod.store.GameMetadata.displayName(requireContext(), shortcut);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not resolve display name for shortcut " + shortcut.file, e);
            return shortcut.desktopName == null || shortcut.desktopName.isEmpty()
                    ? shortcut.name : shortcut.desktopName;
        }
    }

    private Shortcut findShortcut(String shortcutPath) {
        for (Shortcut shortcut : allShortcuts) {
            if (shortcut.file != null && shortcut.file.getPath().equals(shortcutPath)) return shortcut;
        }
        return null;
    }

    private void publishLibraryItems() {
        if (libraryController == null) return;
        ArrayList<LibraryItem> items = new ArrayList<>();
        for (Shortcut shortcut : allShortcuts) {
            String baseName = FileUtils.getBasename(shortcut.file.getPath());
            File userIcon = new File(getImagesDir(false), baseName + ".user.png");
            File autoIcon = new File(getImagesDir(false), baseName + ".png");
            File cover = new File(getImagesDir(true), baseName + ".png");
            File banner = new File(getBannerDir(), baseName + ".png");
            String iconPath = userIcon.exists() ? userIcon.getPath() :
                    (autoIcon.exists() ? autoIcon.getPath() : null);

            items.add(new LibraryItem(
                    shortcut.getRecordId(),
                    shortcut.file.getPath(),
                    displayNameFor(shortcut),
                    shortcut.container != null ? shortcut.container.getName() : "",
                    cover.exists() && artworkChecked(cover) ? cover.getPath() : null,
                    banner.exists() && artworkChecked(banner) ? banner.getPath() : null,
                    iconPath,
                    shortcut.icon,
                    "1".equals(shortcut.getExtra("favorite", "0")),
                    com.winlator.cmod.store.StoreOrigin.of(shortcut)
            ));
        }
        libraryController.setItems(items);
    }

    private void requestArtwork(Shortcut shortcut, String kind) {
        String baseName = FileUtils.getBasename(shortcut.file.getPath());
        File autoIcon = new File(getImagesDir(false), baseName + ".png");
        File cover = new File(getImagesDir(true), baseName + ".png");
        File banner = new File(getBannerDir(), baseName + ".png");

        if ("cover".equals(kind)) {
            requestCover(shortcut, cover, autoIcon);
        } else if ("banner".equals(kind)) {
            requestBanner(shortcut, banner);
        }
    }

    private void requestCover(Shortcut shortcut, File cover, File autoIcon) {
        final String coverKey = "cover:" + shortcut.file.getPath();
        if (!artworkChecked(cover) && artworkRequests.add(coverKey)) {
            fetchCoverFromSteamGrid(shortcut, cover, () -> {
                artworkRequests.remove(coverKey);
                if (getActivity() != null) getActivity().runOnUiThread(this::publishLibraryItems);
            }, () -> {
                artworkRequests.remove(coverKey);
                File exeFile = resolveExeFile(shortcut);
                if (exeFile != null && !autoIcon.exists()) {
                    ExeIconExtractor.extractAsync(exeFile, autoIcon, false, () -> {
                        if (getActivity() != null) getActivity().runOnUiThread(this::publishLibraryItems);
                    });
                }
            });
        }
    }

    private void requestBanner(Shortcut shortcut, File banner) {
        final String bannerKey = "banner:" + shortcut.file.getPath();
        if (!artworkChecked(banner) && artworkRequests.add(bannerKey)) {
            fetchBannerFromSteamGrid(shortcut, banner, () -> {
                artworkRequests.remove(bannerKey);
                if (getActivity() != null) getActivity().runOnUiThread(this::publishLibraryItems);
            }, () -> artworkRequests.remove(bannerKey));
        }
    }

    private void openGameDetails(Shortcut shortcut) {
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

    private void updateShortcutIcon(Uri sourceUri, Shortcut shortcut) {
        try {
            File targetDir = getImagesDir(false);
            String baseName = FileUtils.getBasename(shortcut.file.getPath());
            File destFile = new File(targetDir, baseName + ".user.png");

            try (InputStream is = getContext().getContentResolver().openInputStream(sourceUri);
                 OutputStream os = new FileOutputStream(destFile)) {
                byte[] buffer = new byte[1024];
                int length;
                while ((length = is.read(buffer)) > 0) os.write(buffer, 0, length);
            }

            Toast.makeText(getContext(), UiStrings.get(R.string.l_sc_icon_updated), Toast.LENGTH_SHORT).show();
            loadShortcutsList();

        } catch (Exception e) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_sc_error_saving_icon), Toast.LENGTH_SHORT).show();
        }
    }

    
    private File resolveExeFile(Shortcut item) {
        return com.winlator.cmod.core.GameFiles.executable(item);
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
            shortcutForIconUpdate = shortcut;
            iconPickerLauncher.launch("image/*");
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
            File iconDir = getImagesDir(false);
            File imgFile = new File(iconDir, FileUtils.getBasename(shortcut.file.getPath()) + ".png");
            Bitmap bmp = imgFile.exists() ? BitmapFactory.decodeFile(imgFile.getPath()) : shortcut.icon;
            if (bmp == null) bmp = BitmapFactory.decodeResource(getResources(), R.drawable.icon_wine);
            
            String title = displayNameFor(shortcut);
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
                String title = displayNameFor(shortcut);
                CharSequence oldShortLabel = pinned.getShortLabel();
                CharSequence oldLongLabel = pinned.getLongLabel();
                boolean labelChanged = oldShortLabel == null || !title.contentEquals(oldShortLabel)
                        || oldLongLabel == null || !title.contentEquals(oldLongLabel);

                Intent[] existingIntents = pinned.getIntents();
                Intent[] intents = existingIntents;
                if (intents == null || intents.length == 0) {
                    Intent fallbackIntent = pinned.getIntent();
                    if (fallbackIntent == null) continue;
                    intents = new Intent[] { fallbackIntent };
                } else intents = intents.clone();
                boolean invalidIntent = false;
                for (Intent intent : intents) {
                    if (intent == null) {
                        invalidIntent = true;
                        break;
                    }
                }
                if (invalidIntent) continue;

                int last = intents.length - 1;
                String pinnedPath = intents[last].getStringExtra("shortcut_path");
                boolean pathChanged = !shortcut.file.getPath().equals(pinnedPath);
                if (!labelChanged && !pathChanged) continue;

                // Keep the existing intent and all of its extras. A path is changed only
                // when a successful rename left the pinned shortcut pointing at an old file.
                if (pathChanged) {
                    intents[last] = new Intent(intents[last]).putExtra("shortcut_path", shortcut.file.getPath());
                }

                try {
                    ShortcutInfo.Builder builder = new ShortcutInfo.Builder(context, pinned.getId())
                            .setShortLabel(labelChanged ? title : oldShortLabel)
                            .setLongLabel(labelChanged ? title : oldLongLabel)
                            .setIntents(intents);
                    Icon pinnedIcon = pinned.getIcon();
                    if (pinnedIcon != null) builder.setIcon(pinnedIcon);
                    if (pinned.getActivity() != null) builder.setActivity(pinned.getActivity());
                    if (pinned.getCategories() != null) builder.setCategories(pinned.getCategories());
                    updates.add(builder.build());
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

        Shortcut pathMatch = null;
        if (hasPath) {
            String pinnedPath = intent.getStringExtra("shortcut_path");
            if (pinnedPath == null) return null;
            for (Shortcut candidate : candidates) {
                if (candidate.file != null && sameFilePath(pinnedPath, candidate.file)) {
                    if (pathMatch != null) return null;
                    pathMatch = candidate;
                }
            }
            if (pathMatch == null) return null;
        }

        Shortcut containerMatch = null;
        if (hasContainerId) {
            int containerId = intent.getIntExtra("container_id", Integer.MIN_VALUE);
            if (containerId == Integer.MIN_VALUE) return null;
            for (Shortcut candidate : candidates) {
                if (candidate.container != null && candidate.container.id == containerId) {
                    if (containerMatch != null) return null;
                    containerMatch = candidate;
                }
            }
            if (containerMatch == null) return null;
        }

        if (pathMatch != null && containerMatch != null && pathMatch != containerMatch) return null;
        return pathMatch != null ? pathMatch : containerMatch;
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
