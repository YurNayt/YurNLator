package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.R;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.ListPopupWindow;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.core.ExternalDrives;
import com.winlator.cmod.core.FileManagerSearch;
import com.winlator.cmod.core.ExeIconExtractor;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.store.GameMetadata;
import com.winlator.cmod.store.StoreShortcuts;
import com.winlator.cmod.ui.FileManagerLocations;
import com.winlator.cmod.ui.FileOperation;
import com.winlator.cmod.ui.WinZBottomNavigationView;
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

public class FileManagerFragment extends Fragment {
    static FileManagerFragment atFolder(File folder) {
        FileManagerFragment fragment = new FileManagerFragment();
        Bundle args = new Bundle();
        args.putString(ARG_START_PATH, folder.getAbsolutePath());
        args.putString(ARG_DRIVE_ROOT, folder.getAbsolutePath());
        fragment.setArguments(args);
        return fragment;
    }

    private static final String ARG_START_PATH = "start_path";
    private static final String ARG_DRIVE_ROOT = "drive_root";
    private static final String STATE_CHOOSING_FAVORITE = "choosing_favorite";
    private static final String FAVORITE_PATH = "favorite_path";
    private static final String FAVORITE_ROOT = "favorite_root";
    private static final int SEARCH_LIMIT = 250;
    private static final float DRIVE_ARROW_COLLAPSED = 90f;
    private static final float DRIVE_ARROW_EXPANDED = 270f;

    private RecyclerView recyclerView;
    private TextView tvCurrentPath;
    /** The path as tappable folders from the drive's root (replaces the plain path text). */
    private LinearLayout crumbsRow;
    private android.widget.HorizontalScrollView crumbsScroll;
    private LinearLayout llDriveSelect;
    private LinearLayout driveOptionsPanel;
    private ImageView ivDriveIcon;
    private TextView tvDriveName;
    private TextView tvDriveStorage;
    private ProgressBar pbDriveStorage;
    private List<File> discoveredExternalStorageRoots;
    private File currentDir;
    private File currentDriveRoot;
    private View browserHeader;
    private View browserDivider;
    private View storageCard;
    private View upButton;
    private FileManagerLocations locations;
    private List<File> directoryEntries = Collections.emptyList();
    private LinearLayout searchPanel;
    private EditText searchField;
    private TextView searchStatus;
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final Runnable searchRequest = this::runFileSearch;
    private Future<?> runningSearch;
    private int searchRevision;
    private ContainerManager containerManager;
    private FloatingActionButton fabPaste;
    private File clipboardFile = null;
    private boolean isCutOperation = false;
    private AlertDialog progressDialog;
    private ProgressBar progressBar;
    private TextView progressText;
    private TextView progressPercent;
    private boolean isOperationCancelled = false;
    private boolean choosingFavorite;
    private int viewOrientation;
    private final ActivityResultLauncher<Uri> favoritePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), this::onFavoriteChosen);

    private interface ContainerAction {
        void onContainerSelected(Container container);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        containerManager = new ContainerManager(requireContext());
        choosingFavorite = savedInstanceState != null && savedInstanceState.getBoolean(STATE_CHOOSING_FAVORITE);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.file_manager_fragment, container, false);
        viewOrientation = getResources().getConfiguration().orientation;

        tvCurrentPath = view.findViewById(R.id.TVCurrentPath);
        recyclerView = view.findViewById(R.id.RecyclerViewFiles);
        llDriveSelect = view.findViewById(R.id.LLDriveSelect);
        driveOptionsPanel = view.findViewById(R.id.DriveOptionsPanel);
        ivDriveIcon = view.findViewById(R.id.IVDriveIcon);
        tvDriveName = view.findViewById(R.id.TVDriveName);
        tvDriveStorage = view.findViewById(R.id.TVDriveStorage);
        pbDriveStorage = view.findViewById(R.id.PBDriveStorage);

        browserHeader = view.findViewById(R.id.FileManagerHeader);
        browserDivider = view.findViewById(R.id.FileManagerDivider);
        storageCard = view.findViewById(R.id.FileManagerStorageCard);
        locations = new FileManagerLocations(requireContext());
        FrameLayout root = (FrameLayout) view;
        // The landscape file pane is weighted. Keep Compose's scrollable home outside that measure pass.
        root.addView(locations.getHomeView(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(locations.getPickerView(), new FrameLayout.LayoutParams(0, 0));

        upButton = view.findViewById(R.id.BTUpDir);
        if (upButton != null) {
            upButton.setOnClickListener(v -> {
                collapseDriveOptions();
                if (!closeFileSearch(true) && !goToParent()) leaveFileManager();
            });
        }
        installBreadcrumbs(view);
        installFileSearch(view);
        if (llDriveSelect != null) llDriveSelect.setOnClickListener(v -> toggleDriveOptions());

        fabPaste = view.findViewById(R.id.fabPaste);
        int bottomInset = WinZBottomNavigationView.contentInsetPx(
                requireContext(), getResources().getConfiguration().orientation);
        recyclerView.setPadding(recyclerView.getPaddingLeft(), recyclerView.getPaddingTop(),
                recyclerView.getPaddingRight(), recyclerView.getPaddingBottom() + bottomInset);
        if (fabPaste != null) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) fabPaste.getLayoutParams();
            params.bottomMargin += bottomInset;
            fabPaste.setLayoutParams(params);
            fabPaste.setVisibility(View.GONE);
            fabPaste.setOnClickListener(v -> startPasteOperation());
        }

        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        Bundle args = savedInstanceState != null ? savedInstanceState : getArguments();
        File startDir = null;
        if (args != null) {
            String startPath = args.getString(ARG_START_PATH, "");
            String rootPath = args.getString(ARG_DRIVE_ROOT, "");
            if (!startPath.isEmpty()) startDir = new File(startPath);
            if (!rootPath.isEmpty()) currentDriveRoot = new File(rootPath);
        }

        if (startDir == null || !startDir.isDirectory() || !startDir.canRead()) {
            showLocations();
        } else {
            if (currentDriveRoot == null || !currentDriveRoot.isDirectory()) currentDriveRoot = inferDriveRoot(startDir);
            loadDirectory(isWithinRoot(startDir, currentDriveRoot) ? startDir : currentDriveRoot);
        }
        return view;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        saveLocation(outState);
        outState.putBoolean(STATE_CHOOSING_FAVORITE, choosingFavorite);
    }

    private void saveLocation(Bundle state) {
        if (currentDir != null) state.putString(ARG_START_PATH, currentDir.getAbsolutePath());
        if (currentDriveRoot != null) state.putString(ARG_DRIVE_ROOT, currentDriveRoot.getAbsolutePath());
    }

    @Override
    public void onResume() {
        super.onResume();
        updateLandscapeChrome();
    }

    @Override
    public void onPause() {
        clearToolbarActions();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        cancelFileSearch();
        searchPanel = null;
        searchField = null;
        searchStatus = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        searchExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Do not replace the fragment (and lose a draft) while a dialog is open.
        if (!choosingFavorite && (locations == null || !locations.getHasFileDialog())) refreshOrientation();
    }

    private void refreshOrientation() {
        if (!isAdded() || getView() == null || viewOrientation == getResources().getConfiguration().orientation) return;

        Bundle args = new Bundle();
        saveLocation(args);

        FileManagerFragment replacement = new FileManagerFragment();
        replacement.setArguments(args);
        getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.FLFragmentContainer, replacement)
                .commitAllowingStateLoss();
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void updateLandscapeChrome() {
        if (!(requireActivity() instanceof MainActivity)) return;
        MainActivity activity = (MainActivity) requireActivity();
        boolean landscape = isLandscape();
        activity.setBottomNavigationVisible(!landscape);
        activity.setMainToolbarVisible(false);

        Toolbar toolbar = activity.findViewById(R.id.Toolbar);
        if (toolbar != null) toolbar.getMenu().clear();
    }

    private void addToolbarDestination(Menu menu, int id, int icon, String title, int destination) {
        MenuItem item = menu.add(Menu.NONE, id, Menu.NONE, title);
        item.setIcon(icon);
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        item.setOnMenuItemClickListener(clicked -> {
            clearToolbarActions();
            if (requireActivity() instanceof MainActivity) {
                MainActivity activity = (MainActivity) requireActivity();
                activity.setBottomNavigationVisible(true);
                activity.navigateToMainDestination(destination);
            }
            return true;
        });
    }

    private void clearToolbarActions() {
        if (!isAdded()) return;
        Toolbar toolbar = requireActivity().findViewById(R.id.Toolbar);
        if (toolbar != null) toolbar.getMenu().clear();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundedBackground(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(WinlatorLegacyTheme.cornerRadiusPx(requireContext()));
        return drawable;
    }

    private String normalizeFilePath(String path) {
        if (path == null) return "";
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return new File(path).getAbsolutePath();
        }
    }

    private boolean samePath(File first, File second) {
        if (first == null || second == null) return false;
        return normalizeFilePath(first.getAbsolutePath()).equals(normalizeFilePath(second.getAbsolutePath()));
    }

    private boolean isWithinRoot(File file, File root) {
        if (file == null || root == null) return true;
        String filePath = normalizeFilePath(file.getAbsolutePath());
        String rootPath = normalizeFilePath(root.getAbsolutePath());
        return filePath.equals(rootPath) || filePath.startsWith(rootPath + File.separator);
    }

    private void toggleDriveOptions() {
        if (driveOptionsPanel == null) return;
        boolean opening = driveOptionsPanel.getVisibility() != View.VISIBLE;
        if (opening) populateDriveOptions();
        driveOptionsPanel.setVisibility(opening ? View.VISIBLE : View.GONE);
        View arrow = getView() != null ? getView().findViewById(R.id.IVDriveArrow) : null;
        if (arrow != null) arrow.animate().rotation(opening ? DRIVE_ARROW_EXPANDED : DRIVE_ARROW_COLLAPSED).setDuration(120).start();
    }

    private void collapseDriveOptions() {
        if (driveOptionsPanel != null) driveOptionsPanel.setVisibility(View.GONE);
        View arrow = getView() != null ? getView().findViewById(R.id.IVDriveArrow) : null;
        if (arrow != null) arrow.animate().rotation(DRIVE_ARROW_COLLAPSED).setDuration(100).start();
    }

    private View createDriveOptionRow(String titleText, String subtitleText, boolean selected, Runnable action) {
        return createDriveOptionRow(titleText, subtitleText, selected, 0, action);
    }

    private View createDriveOptionRow(String titleText, String subtitleText, boolean selected, int iconRes, Runnable action) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(8), dp(10), dp(8));
        row.setMinimumHeight(dp(52));
        row.setClickable(true);
        row.setFocusable(true);
        if (selected) {
            row.setBackground(roundedBackground(WinlatorLegacyTheme.surfaceVariant(requireContext())));
        }

        if (iconRes != 0) {
            ImageView icon = new ImageView(requireContext());
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(WinlatorLegacyTheme.onSurface(requireContext())));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
            iconParams.setMarginEnd(dp(10));
            row.addView(icon, iconParams);
        }

        LinearLayout labels = new LinearLayout(requireContext());
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams labelsLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

        TextView title = new TextView(requireContext());
        title.setText(titleText);
        title.setTextSize(15);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setTextColor(WinlatorLegacyTheme.onSurface(requireContext()));
        labels.addView(title);

        if (subtitleText != null && !subtitleText.isEmpty()) {
            TextView subtitle = new TextView(requireContext());
            subtitle.setText(subtitleText);
            subtitle.setTextSize(12);
            subtitle.setTextColor(WinlatorLegacyTheme.onSurfaceVariant(requireContext()));
            subtitle.setPadding(0, dp(1), 0, 0);
            labels.addView(subtitle);
        }
        row.addView(labels, labelsLp);

        if (selected) {
            TextView check = new TextView(requireContext());
            check.setText("✓");
            check.setTextSize(18);
            check.setGravity(Gravity.CENTER);
            check.setTextColor(WinlatorLegacyTheme.onSurface(requireContext()));
            row.addView(check, new LinearLayout.LayoutParams(dp(34), dp(34)));
        }

        row.setOnClickListener(v -> {
            collapseDriveOptions();
            action.run();
        });
        return row;
    }

    private List<File> getExternalStorageRoots() {
        java.util.LinkedHashMap<String, File> roots = new java.util.LinkedHashMap<>();
        StorageManager storageManager = requireContext().getSystemService(StorageManager.class);
        if (storageManager != null) {
            for (StorageVolume volume : storageManager.getStorageVolumes()) {
                if (volume.isPrimary() || !isMounted(volume.getState())) continue;
                File directory = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                        ? volume.getDirectory() : null;
                if (directory == null && volume.getUuid() != null) directory = new File("/storage", volume.getUuid());
                addExternalStorageRoot(roots, directory);
            }
        }

        File[] appExternalDirs = requireContext().getExternalFilesDirs(null);
        if (appExternalDirs != null) {
            for (File appDir : appExternalDirs) {
                if (appDir == null || !isMounted(Environment.getExternalStorageState(appDir))) continue;
                addExternalStorageRoot(roots, ExternalDrives.volumeRoot(appDir));
            }
        }

        ArrayList<File> result = new ArrayList<>(roots.values());
        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    private static boolean isMounted(String state) {
        return Environment.MEDIA_MOUNTED.equals(state) || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
    }

    private void addExternalStorageRoot(java.util.Map<String, File> roots, File directory) {
        if (directory == null || samePath(directory, Environment.getExternalStorageDirectory())) return;
        File available = ExternalDrives.readableDirectory(directory);
        if (available == null || available.list() == null) return;
        File volume = ExternalDrives.volumeRoot(available);
        String key = volume != null ? volume.getName().toLowerCase(Locale.ROOT) : normalizeFilePath(available.getAbsolutePath());
        roots.putIfAbsent(key, available);
    }

    private void discoverExternalStorage() {
        List<File> found = getExternalStorageRoots();
        discoveredExternalStorageRoots = found.isEmpty() ? null : found;
        if (currentDir == null) {
            showLocations();
        } else if (!found.isEmpty()) {
            populateDriveOptions();
            if (driveOptionsPanel != null) driveOptionsPanel.setVisibility(View.VISIBLE);
            View arrow = getView() != null ? getView().findViewById(R.id.IVDriveArrow) : null;
            if (arrow != null) {
                arrow.animate().cancel();
                arrow.setRotation(DRIVE_ARROW_EXPANDED);
            }
        }
        if (found.isEmpty()) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_no_external_storage_found), Toast.LENGTH_SHORT).show();
        }
    }

    private void leaveFileManager() {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).leaveSubScreen();
    }

    private SharedPreferences locationPreferences() {
        return requireContext().getSharedPreferences("file_manager_locations", Context.MODE_PRIVATE);
    }

    private void chooseFavoriteFolder() {
        if (choosingFavorite) return;
        try {
            choosingFavorite = true;
            favoritePicker.launch(null);
        } catch (ActivityNotFoundException e) {
            choosingFavorite = false;
            Toast.makeText(requireContext(), UiStrings.get(R.string.l_fm_folder_picker_unavailable), Toast.LENGTH_SHORT).show();
        }
    }

    private void onFavoriteChosen(@Nullable Uri uri) {
        choosingFavorite = false;
        if (uri != null) {
            File folder = resolveFavoriteTree(uri);
            if (folder == null) {
                Toast.makeText(requireContext(), UiStrings.get(R.string.l_fm_folder_is_not_accessible), Toast.LENGTH_SHORT).show();
            } else {
                locationPreferences().edit()
                        .putString(FAVORITE_PATH, normalizeFilePath(folder.getAbsolutePath()))
                        .putString(FAVORITE_ROOT, normalizeFilePath(inferDriveRoot(folder).getAbsolutePath()))
                        .apply();
                if (getView() != null) showLocations();
            }
        }
        refreshOrientation();
    }

    // The local file manager needs a filesystem path. A document ID is not a path for other providers.
    private File resolveFavoriteTree(Uri uri) {
        if (!"com.android.externalstorage.documents".equals(uri.getAuthority())) return null;
        String id;
        try {
            id = DocumentsContract.getTreeDocumentId(uri);
        } catch (IllegalArgumentException e) {
            return null;
        }
        int separator = id.indexOf(':');
        if (separator <= 0) return null;
        String volume = id.substring(0, separator);
        String relative = id.substring(separator + 1);
        File root;
        if ("primary".equalsIgnoreCase(volume)) {
            root = Environment.getExternalStorageDirectory();
        } else {
            if (!volume.matches("[A-Za-z0-9-]+")) return null;
            root = new File("/storage", volume);
        }
        root = ExternalDrives.readableDirectory(root);
        if (root == null) return null;
        File folder = new File(root, relative);
        return isWithinRoot(folder, root) ? ExternalDrives.readableDirectory(folder) : null;
    }

    private void removeFavoriteFolder() {
        locationPreferences().edit().remove(FAVORITE_PATH).remove(FAVORITE_ROOT).apply();
    }

    private void openFavoriteFolder(File folder, File root) {
        File availableFolder = ExternalDrives.readableDirectory(folder);
        File availableRoot = ExternalDrives.readableDirectory(root);
        if (availableFolder == null || availableRoot == null || !isWithinRoot(availableFolder, availableRoot)) {
            Toast.makeText(requireContext(), UiStrings.get(R.string.l_fm_folder_is_not_accessible), Toast.LENGTH_SHORT).show();
            return;
        }
        openDrive(availableFolder, availableRoot);
    }

    private FileManagerLocations.Location location(int title, String detail, Runnable open) {
        return new FileManagerLocations.Location(UiStrings.get(title), detail, open);
    }

    private FileManagerLocations.Location scanLocation() {
        return location(R.string.l_fm_add_external_storage, UiStrings.get(discoveredExternalStorageRoots == null
                ? R.string.l_fm_find_sd_card_or_usb_storage : R.string.l_fm_scan_again), this::discoverExternalStorage);
    }

    private void showLocations() {
        collapseDriveOptions();
        closeFileSearch(false);
        currentDir = null;
        currentDriveRoot = null;
        browserHeader.setVisibility(View.GONE);
        browserDivider.setVisibility(View.GONE);
        recyclerView.setVisibility(View.GONE);
        if (fabPaste != null) fabPaste.setVisibility(View.GONE);
        locations.getHomeView().setVisibility(View.VISIBLE);

        File storage = Environment.getExternalStorageDirectory();
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File driveD = downloads.isDirectory() ? downloads : storage;
        File rootFs = ImageFs.find(requireContext()).getRootDir();
        List<FileManagerLocations.Location> drives = java.util.Arrays.asList(
                location(R.string.l_fm_device_storage, UiStrings.get(R.string.l_fm_drive_f), () -> openDrive(storage, storage)),
                location(R.string.l_fm_drive_d, UiStrings.get(R.string.l_fm_downloads), () -> openDrive(driveD, driveD)),
                location(R.string.l_fm_drive_c, UiStrings.get(R.string.l_fm_wine_system), this::handleDriveCSelection),
                location(R.string.l_fm_drive_z, "RootFS", () -> openDrive(rootFs, rootFs)));
        List<FileManagerLocations.Location> external = new ArrayList<>();
        if (discoveredExternalStorageRoots != null) {
            for (File root : discoveredExternalStorageRoots) {
                external.add(location(R.string.l_fm_external_storage, root.getAbsolutePath(), () -> openDrive(root, root)));
            }
        }
        locations.showHome(isLandscape(), drives, favoriteLocation(), external, scanLocation(), this::leaveFileManager,
                this::chooseFavoriteFolder, () -> {
            removeFavoriteFolder();
            showLocations();
        });
    }

    private FileManagerLocations.Location favoriteLocation() {
        SharedPreferences prefs = locationPreferences();
        String path = prefs.getString(FAVORITE_PATH, null);
        String rootPath = prefs.getString(FAVORITE_ROOT, null);
        if (path == null || rootPath == null) return null;
        File folder = new File(path);
        File root = new File(rootPath);
        String name = folder.getName().isEmpty() ? path : folder.getName();
        return new FileManagerLocations.Location(name, path, () -> openFavoriteFolder(folder, root));
    }

    private void populateDriveOptions() {
        if (driveOptionsPanel == null) return;
        driveOptionsPanel.removeAllViews();
        android.widget.ScrollView scroll = new android.widget.ScrollView(requireContext());
        LinearLayout rows = new LinearLayout(requireContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        driveOptionsPanel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(isLandscape() ? 128 : 220)));
        FileManagerLocations.Location favorite = favoriteLocation();
        if (favorite != null) {
            rows.addView(createDriveOptionRow(UiStrings.get(R.string.l_fm_favorite_folder), favorite.getTitle(),
                    samePath(currentDir, new File(favorite.getDetail())), R.drawable.ui_ic_favorite, favorite.getOpen()));
        }

        // Same letters as a new container's drives: D: = Download, F: = the whole internal storage.
        File fRoot = Environment.getExternalStorageDirectory();
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File dRoot = downloads.exists() ? downloads : fRoot;
        rows.addView(createDriveOptionRow(
                UiStrings.get(R.string.l_fm_drive_f), UiStrings.get(R.string.l_fm_internal_storage), samePath(currentDriveRoot, fRoot) && !samePath(dRoot, fRoot),
                () -> openDrive(fRoot, fRoot)));
        rows.addView(createDriveOptionRow(
                UiStrings.get(R.string.l_fm_drive_d), UiStrings.get(R.string.l_fm_downloads), samePath(currentDriveRoot, dRoot), () -> openDrive(dRoot, dRoot)));

        boolean inDriveC = currentDir != null && normalizeFilePath(currentDir.getAbsolutePath()).contains("/.wine/drive_c");
        rows.addView(createDriveOptionRow(
                UiStrings.get(R.string.l_fm_drive_c), UiStrings.get(R.string.l_fm_wine_system), inDriveC, this::handleDriveCSelection));

        File rootFs = new File(requireContext().getFilesDir(), "imagefs");
        rows.addView(createDriveOptionRow(
                UiStrings.get(R.string.l_fm_drive_z), "RootFS", samePath(currentDriveRoot, rootFs), () -> {
                    if (rootFs.exists()) openDrive(rootFs, rootFs);
                    else Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_rootfs_not_found), Toast.LENGTH_SHORT).show();
                }));

        if (discoveredExternalStorageRoots != null) {
            for (File external : discoveredExternalStorageRoots) {
                rows.addView(createDriveOptionRow(
                        UiStrings.get(R.string.l_fm_external_storage), external.getName(), samePath(currentDriveRoot, external), () -> openDrive(external, external)));
            }
        }

        rows.addView(createDriveOptionRow(
                UiStrings.get(R.string.l_fm_add_external_storage),
                discoveredExternalStorageRoots == null ? UiStrings.get(R.string.l_fm_find_sd_card_or_usb_storage) : UiStrings.get(R.string.l_fm_scan_again),
                false,
                this::discoverExternalStorage));
    }

    private void openDrive(File directory, File driveRoot) {
        if (directory == null || !directory.exists() || !directory.isDirectory() || !directory.canRead()) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_storage_is_not_accessible), Toast.LENGTH_SHORT).show();
            return;
        }
        currentDriveRoot = driveRoot != null ? driveRoot : inferDriveRoot(directory);
        loadDirectory(directory);
        populateDriveOptions();
    }

    private File inferDriveRoot(File directory) {
        if (directory == null) return Environment.getExternalStorageDirectory();
        String path = normalizeFilePath(directory.getAbsolutePath());
        String primary = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String dl = normalizeFilePath(downloads.getAbsolutePath());
        if (path.equals(dl) || path.startsWith(dl + File.separator)) return downloads;
        if (path.equals(primary) || path.startsWith(primary + File.separator)) {
            return Environment.getExternalStorageDirectory();
        }

        int driveCIndex = path.indexOf("/.wine/drive_c");
        if (driveCIndex >= 0) {
            return new File(path.substring(0, driveCIndex + "/.wine/drive_c".length()));
        }

        File external = ExternalDrives.volumeRoot(new File(path));
        if (external != null && external.isDirectory()) return external;

        File imageFs = new File(requireContext().getFilesDir(), "imagefs");
        String imageFsPath = normalizeFilePath(imageFs.getAbsolutePath());
        if (path.equals(imageFsPath) || path.startsWith(imageFsPath + File.separator)) return imageFs;
        return directory;
    }

    private void updateStorageMeter() {
        if (tvDriveStorage == null || pbDriveStorage == null) return;
        File target = currentDriveRoot != null ? currentDriveRoot : currentDir;
        if (target == null || !target.exists()) return;

        try {
            StatFs stat = new StatFs(target.getAbsolutePath());
            long total = stat.getTotalBytes();
            long free = stat.getAvailableBytes();
            long used = Math.max(0L, total - free);
            int percent = total > 0 ? Math.min(100, Math.round((used * 100f) / total)) : 0;
            tvDriveStorage.setText(Formatter.formatShortFileSize(requireContext(), used) + " / " +
                    Formatter.formatShortFileSize(requireContext(), total));
            pbDriveStorage.setMax(100);
            pbDriveStorage.setProgress(percent);
        } catch (Exception ignored) {
            tvDriveStorage.setText("");
            pbDriveStorage.setProgress(0);
        }
    }

    private void handleDriveCSelection() {
        ArrayList<Container> containers = containerManager.getContainers();
        if (containers == null || containers.isEmpty()) {
            new AlertDialog.Builder(getContext())
                    .setTitle(UiStrings.get(R.string.l_fm_no_containers))
                    .setMessage(UiStrings.get(R.string.l_fm_you_need_to_create_a_container))
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        locations.chooseContainer(UiStrings.get(R.string.l_fm_select_container_drive_c), containers, this::navigateToContainerDriveC);
    }

    private void navigateToContainerDriveC(Container container) {
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        File windowsDir = new File(driveC, "windows");
        if (driveC.exists() && driveC.isDirectory() && windowsDir.exists()) {
            openDrive(driveC, driveC);
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_opened_c_1_s, container.getName()), Toast.LENGTH_SHORT).show();
        } else {
            new AlertDialog.Builder(getContext())
                    .setTitle(UiStrings.get(R.string.l_fm_drive_c_not_initialized))
                    .setMessage(UiStrings.get(R.string.l_fm_the_wine_system_files_drive_c, container.getName()) +
                            UiStrings.get(R.string.l_fm_please_run_this_container_once_to))
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    /**
     * Back gesture inside the file manager: closes the drive list, else goes up a folder within
     * the drive. False at the drive's root: the screen is left as usual.
     */
    public boolean handleBack() {
        if (driveOptionsPanel != null && driveOptionsPanel.getVisibility() == View.VISIBLE) {
            collapseDriveOptions();
            return true;
        }
        return closeFileSearch(true) || goToParent();
    }

    private boolean goToParent() {
        if (currentDir == null || currentDriveRoot == null || samePath(currentDir, currentDriveRoot)) return false;
        File parent = currentDir.getParentFile();
        if (parent != null && isWithinRoot(parent, currentDriveRoot)) {
            loadDirectory(parent);
        } else {
            Toast.makeText(requireContext(), UiStrings.get(R.string.l_fm_folder_is_not_accessible), Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void installBreadcrumbs(View view) {
        tvCurrentPath = view.findViewById(R.id.TVCurrentPath);
        LinearLayout card = view.findViewById(R.id.FileManagerPathCard);
        if (card == null) return;
        if (tvCurrentPath != null) tvCurrentPath.setVisibility(View.GONE);
        crumbsScroll = new android.widget.HorizontalScrollView(requireContext());
        crumbsScroll.setHorizontalScrollBarEnabled(false);
        crumbsRow = new LinearLayout(requireContext());
        crumbsRow.setOrientation(LinearLayout.HORIZONTAL);
        crumbsRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        crumbsScroll.addView(crumbsRow, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(crumbsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void installFileSearch(View view) {
        View searchButton = view.findViewById(R.id.BTFileSearch);
        Context context = requireContext();
        int foreground = WinlatorLegacyTheme.onSurface(context);
        int surface = WinlatorLegacyTheme.surface(context);
        searchButton.setOnClickListener(v -> {
            if (!closeFileSearch(true)) openFileSearch();
        });

        searchPanel = new LinearLayout(context);
        searchPanel.setOrientation(LinearLayout.VERTICAL);
        searchPanel.setVisibility(View.GONE);
        searchField = new EditText(context);
        searchField.setSingleLine(true);
        searchField.setTextColor(foreground);
        searchField.setHintTextColor(WinlatorLegacyTheme.onSurfaceVariant(context));
        GradientDrawable fieldBackground = roundedBackground(surface);
        fieldBackground.setStroke(dp(1), WinlatorLegacyTheme.outlineVariant(context));
        searchField.setBackground(fieldBackground);
        searchField.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchField.setMinHeight(dp(44));
        searchField.setHint(R.string.l_fm_search_hint);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        searchPanel.addView(searchField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        searchStatus = new TextView(context);
        searchStatus.setTextColor(WinlatorLegacyTheme.onSurfaceVariant(context));
        searchStatus.setPadding(dp(4), dp(2), dp(4), dp(4));
        searchPanel.addView(searchStatus);
        LinearLayout header = (LinearLayout) browserHeader;
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boolean landscape = isLandscape();
        searchParams.topMargin = dp(landscape ? 2 : 10);
        searchParams.bottomMargin = dp(landscape ? 10 : 0);
        // Put the input above the other controls on short landscape screens.
        header.addView(searchPanel, landscape ? 0 : 1, searchParams);

        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { queueFileSearch(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchField.setOnEditorActionListener((field, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
            return true;
        });
    }

    private void openFileSearch() {
        if (currentDir == null || searchPanel == null) return;
        collapseDriveOptions();
        searchPanel.setVisibility(View.VISIBLE);
        storageCard.setVisibility(View.GONE);
        searchStatus.setVisibility(View.GONE);
        EditText field = searchField;
        field.requestFocus();
        field.post(() -> {
            if (searchField != field || searchPanel.getVisibility() != View.VISIBLE) return;
            InputMethodManager keyboard = field.getContext().getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private boolean closeFileSearch(boolean restoreList) {
        if (searchPanel == null || searchPanel.getVisibility() != View.VISIBLE) return false;
        cancelFileSearch();
        searchPanel.setVisibility(View.GONE);
        storageCard.setVisibility(View.VISIBLE);
        InputMethodManager keyboard = searchField.getContext().getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        searchField.clearFocus();
        searchField.setText("");
        if (restoreList) showFileEntries(directoryEntries, null);
        return true;
    }

    private void cancelFileSearch() {
        searchRevision++;
        searchHandler.removeCallbacks(searchRequest);
        if (runningSearch != null) {
            runningSearch.cancel(true);
            runningSearch = null;
        }
    }

    private void queueFileSearch() {
        if (searchPanel == null || searchPanel.getVisibility() != View.VISIBLE || currentDir == null) return;
        cancelFileSearch();
        if (searchField.getText().toString().trim().isEmpty()) {
            searchStatus.setVisibility(View.GONE);
            showFileEntries(directoryEntries, null);
        } else {
            showFileEntries(Collections.emptyList(), currentDir);
            searchStatus.setText(R.string.l_fm_searching);
            searchStatus.setVisibility(View.VISIBLE);
            searchHandler.postDelayed(searchRequest, 250);
        }
    }

    private void runFileSearch() {
        if (searchPanel == null || searchPanel.getVisibility() != View.VISIBLE || currentDir == null) return;
        File directory = currentDir;
        String query = searchField.getText().toString();
        int revision = searchRevision;
        runningSearch = searchExecutor.submit(() -> {
            try {
                List<File> matches = FileManagerSearch.find(directory, query, SEARCH_LIMIT + 1);
                sortFileEntries(matches);
                searchHandler.post(() -> {
                    if (revision != searchRevision || searchStatus == null) return;
                    boolean limited = matches.size() > SEARCH_LIMIT;
                    List<File> results = limited ? matches.subList(0, SEARCH_LIMIT) : matches;
                    showFileEntries(results, directory);
                    searchStatus.setText(results.isEmpty() ? UiStrings.get(R.string.l_fm_search_empty)
                            : UiStrings.get(limited ? R.string.l_fm_search_limited : R.string.l_fm_search_count, results.size()));
                });
            } catch (IOException | SecurityException error) {
                searchHandler.post(() -> {
                    if (revision == searchRevision && searchStatus != null) searchStatus.setText(R.string.l_fm_search_failed);
                });
            }
        });
    }

    private void showFileEntries(List<File> files, @Nullable File searchDirectory) {
        recyclerView.setAdapter(new FileAdapter(files, searchDirectory));
    }

    /** "D: › Games › Foo": every folder from the drive's root, tap to go there. */
    private void buildBreadcrumbs(File dir) {
        if (crumbsRow == null || !isAdded()) return;
        crumbsRow.removeAllViews();
        File root = currentDriveRoot != null && isWithinRoot(dir, currentDriveRoot) ? currentDriveRoot : dir;
        ArrayList<File> chain = new ArrayList<>();
        for (File f = dir; f != null; f = f.getParentFile()) {
            chain.add(0, f);
            if (samePath(f, root)) break;
        }
        int muted = WinlatorLegacyTheme.onSurfaceVariant(requireContext());
        int strong = WinlatorLegacyTheme.onSurface(requireContext());
        int primary = WinlatorLegacyTheme.primary(requireContext());
        for (int i = 0; i < chain.size(); i++) {
            File target = chain.get(i);
            boolean last = i == chain.size() - 1;
            if (i > 0) {
                TextView sep = new TextView(requireContext());
                sep.setText("›");
                sep.setTextSize(15);
                sep.setTextColor(muted);
                sep.setPadding(dp(2), 0, dp(2), 0);
                crumbsRow.addView(sep);
            }
            TextView crumb = new TextView(requireContext());
            String label = i == 0 && tvDriveName != null ? tvDriveName.getText().toString() : target.getName();
            crumb.setText(label);
            crumb.setTextSize(13);
            crumb.setMaxLines(1);
            crumb.setTextColor(last ? strong : muted);
            if (last) crumb.setTypeface(crumb.getTypeface(), android.graphics.Typeface.BOLD);
            crumb.setPadding(dp(8), dp(6), dp(8), dp(6));
            if (!last) {
                int rippleColor = android.graphics.Color.argb(36, android.graphics.Color.red(primary), android.graphics.Color.green(primary), android.graphics.Color.blue(primary));
                crumb.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(rippleColor), null, roundedBackground(android.graphics.Color.WHITE)));
                crumb.setOnClickListener(v -> loadDirectory(target));
            }
            crumbsRow.addView(crumb);
        }
        if (crumbsScroll != null) crumbsScroll.post(() -> crumbsScroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void loadDirectory(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || !dir.canRead()) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_folder_is_not_accessible), Toast.LENGTH_SHORT).show();
            return;
        }

        if (!samePath(dir, currentDir)) closeFileSearch(false);
        currentDir = dir;
        if (currentDriveRoot == null) currentDriveRoot = inferDriveRoot(dir);
        locations.getHomeView().setVisibility(View.GONE);
        browserHeader.setVisibility(View.VISIBLE);
        browserDivider.setVisibility(View.VISIBLE);
        recyclerView.setVisibility(View.VISIBLE);
        if (upButton != null) upButton.setContentDescription(UiStrings.get(samePath(dir, currentDriveRoot)
                ? R.string.l_fm_close : R.string.l_fm_parent_folder));
        if (tvCurrentPath != null) tvCurrentPath.setText(dir.getAbsolutePath());
        // The drive is the one chosen (its root), not guessed from the folder: F: stays F: inside Download.
        updateDriveButtonLabel(currentDriveRoot != null ? currentDriveRoot : dir);
        buildBreadcrumbs(dir);
        updateStorageMeter();

        File[] files = dir.listFiles();
        List<File> fileList = new ArrayList<>();
        // Android's shared storage (FUSE) can list a folder twice; names in one folder are unique.
        if (files != null) {
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (File f : files) if (seen.add(f.getName())) fileList.add(f);
        }

        sortFileEntries(fileList);
        directoryEntries = fileList;
        if (searchPanel.getVisibility() == View.VISIBLE) queueFileSearch();
        else showFileEntries(fileList, null);
        if (fabPaste != null) fabPaste.setVisibility(clipboardFile != null ? View.VISIBLE : View.GONE);
    }

    private static void sortFileEntries(List<File> files) {
        Collections.sort(files, (f1, f2) -> {
            if (f1.isDirectory() && !f2.isDirectory()) return -1;
            if (!f1.isDirectory() && f2.isDirectory()) return 1;
            if (!f1.isDirectory() && !f2.isDirectory()) {
                boolean isExe1 = isExecutable(f1);
                boolean isExe2 = isExecutable(f2);
                if (isExe1 && !isExe2) return -1;
                if (!isExe1 && isExe2) return 1;
            }
            return f1.getName().compareToIgnoreCase(f2.getName());
        });
    }

    private void updateDriveButtonLabel(File dir) {
        if (tvDriveName == null || ivDriveIcon == null) return;

        String path = normalizeFilePath(dir.getAbsolutePath());
        String primary = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        String dl = normalizeFilePath(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath());
        if (path.contains("/.wine/drive_c")) {
            tvDriveName.setText(UiStrings.get(R.string.l_fm_drive_c));
            ivDriveIcon.setImageResource(R.drawable.icon_wine);
        } else if (path.equals(dl) || path.startsWith(dl + File.separator)) {
            tvDriveName.setText(UiStrings.get(R.string.l_fm_drive_d));
            ivDriveIcon.setImageResource(R.drawable.ic_internal_storage);
        } else if (path.equals(primary) || path.startsWith(primary + File.separator)) {
            tvDriveName.setText(UiStrings.get(R.string.l_fm_drive_f));
            ivDriveIcon.setImageResource(R.drawable.ic_internal_storage);
        } else if (ExternalDrives.volumeRoot(new File(path)) != null) {
            tvDriveName.setText(UiStrings.get(R.string.l_fm_external_storage));
            ivDriveIcon.setImageResource(R.drawable.ic_internal_storage);
        } else {
            tvDriveName.setText(UiStrings.get(R.string.l_fm_drive_z));
            ivDriveIcon.setImageResource(android.R.drawable.ic_menu_manage);
        }
    }

    private void performContainerAction(boolean alwaysShowPicker, ContainerAction action) {
        ArrayList<Container> containers = containerManager.getContainers();
        if (containers == null || containers.isEmpty()) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_create_a_container_first), Toast.LENGTH_SHORT).show();
            return;
        }

        if (!alwaysShowPicker && containers.size() == 1) {
            action.onContainerSelected(containers.get(0));
        } else {
            locations.chooseContainer(UiStrings.get(R.string.l_fm_select_container), containers, action::onContainerSelected);
        }
    }

    private File getRemovableStorageRoot(File file) {
        if (file == null) return null;
        String path = normalizeFilePath(file.getAbsolutePath());
        if (!path.startsWith("/storage/")) return null;

        String rest = path.substring("/storage/".length());
        int slash = rest.indexOf('/');
        String volume = slash >= 0 ? rest.substring(0, slash) : rest;
        if (volume.isEmpty() || volume.equals("emulated") || volume.equals("self")) return null;

        File root = new File("/storage/" + volume);
        return root.exists() && root.isDirectory() ? root : null;
    }

    private void setDriveMapping(Container container, String letter, String path) {
        StringBuilder rebuilt = new StringBuilder();
        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String existingLetter = drive[0].replace(":", "").trim().toUpperCase(Locale.ENGLISH);
            if (existingLetter.equals(letter)) continue;
            rebuilt.append(existingLetter).append(':').append(drive[1]);
        }
        rebuilt.append(letter).append(':').append(path);
        container.setDrives(rebuilt.toString());
        container.saveData();
    }

    private boolean ensureExternalStorageMapped(Container container, File file) {
        // Cards seen as /mnt/media_rw/<id> too (core/ExternalDrives): those were taken for internal
        // storage, no drive was added and the game failed with "path not found".
        if (true) return com.winlator.cmod.core.ExternalDrives.ensureMapped(container, file);
        File volumeRoot = getRemovableStorageRoot(file);
        if (volumeRoot == null) return true;

        String filePath = normalizeFilePath(file.getAbsolutePath());
        String volumePath = normalizeFilePath(volumeRoot.getAbsolutePath());
        String volumeName = volumeRoot.getName();
        boolean[] used = new boolean[26];

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String letter = drive[0].replace(":", "").trim().toUpperCase(Locale.ENGLISH);
            if (letter.length() == 1) {
                int index = letter.charAt(0) - 'A';
                if (index >= 0 && index < used.length) used[index] = true;
            }

            String mappedPath = normalizeFilePath(drive[1]);
            if (!mappedPath.isEmpty() && (filePath.equals(mappedPath) || filePath.startsWith(mappedPath + File.separator))) {
                WineUtils.createDosdevicesSymlinks(container);
                return true;
            }

            String legacyRoot = normalizeFilePath("/mnt/media_rw/" + volumeName);
            if (mappedPath.equals(legacyRoot) || mappedPath.startsWith(legacyRoot + File.separator)) {
                setDriveMapping(container, letter, volumePath);
                WineUtils.createDosdevicesSymlinks(container);
                return true;
            }
        }

        char driveLetter = 0;
        for (char candidate = 'E'; candidate <= 'Y'; candidate++) {
            int index = candidate - 'A';
            if (!used[index]) {
                driveLetter = candidate;
                break;
            }
        }
        if (driveLetter == 0) return false;

        setDriveMapping(container, String.valueOf(driveLetter), volumePath);
        WineUtils.createDosdevicesSymlinks(container);
        return true;
    }

    private String getContainerWineHome(Container container) {
        File imagefs = new File(requireContext().getFilesDir(), "imagefs");
        String imagefsPath = normalizeFilePath(imagefs.getAbsolutePath());
        String rootPath = normalizeFilePath(container.getRootDir().getAbsolutePath());
        return rootPath.startsWith(imagefsPath)
                ? rootPath.substring(imagefsPath.length())
                : "/home/" + ImageFs.USER;
    }

    private String toDesktopWindowsPath(File file, Container container) {
        String filePath = normalizeFilePath(file.getAbsolutePath());
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        String driveCPath = normalizeFilePath(driveC.getAbsolutePath());
        if (filePath.equals(driveCPath) || filePath.startsWith(driveCPath + File.separator)) {
            String rel = filePath.substring(driveCPath.length()).replace(File.separatorChar, '\\');
            while (rel.startsWith("\\")) rel = rel.substring(1);
            return "C:\\" + rel;
        }

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String driveLetter = drive[0].replace(":", "").trim();
            String drivePath = normalizeFilePath(drive[1]);
            if (driveLetter.isEmpty() || drivePath.isEmpty()) continue;
            if (filePath.equals(drivePath) || filePath.startsWith(drivePath + File.separator)) {
                String relativePath = filePath.substring(drivePath.length()).replace(File.separatorChar, '\\');
                while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
                return driveLetter.toUpperCase(Locale.ENGLISH) + ":\\" + relativePath;
            }
        }

        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String downloadsPath = normalizeFilePath(downloadsDir.getAbsolutePath());
        if (filePath.equals(downloadsPath) || filePath.startsWith(downloadsPath + File.separator)) {
            String relativePath = filePath.substring(downloadsPath.length()).replace(File.separatorChar, '\\');
            while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
            return "D:\\" + relativePath;
        }

        String externalPath = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (filePath.equals(externalPath) || filePath.startsWith(externalPath + File.separator)) {
            String relativePath = filePath.substring(externalPath.length()).replace(File.separatorChar, '\\');
            while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
            return "D:\\" + relativePath;
        }
        return "Z:" + filePath.replace('/', '\\');
    }

    private String toDesktopPath(File file, Container container) {
        File parent = file.getParentFile();
        if (parent == null) return "";
        String parentPath = normalizeFilePath(parent.getAbsolutePath());

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String driveLetter = drive[0].replace(":", "").trim();
            String drivePath = normalizeFilePath(drive[1]);
            if (driveLetter.isEmpty() || drivePath.isEmpty()) continue;
            if (parentPath.equals(drivePath) || parentPath.startsWith(drivePath + File.separator)) {
                String relativePath = parentPath.substring(drivePath.length()).replace(File.separatorChar, '/');
                while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
                String basePath = getContainerWineHome(container) + "/.wine/dosdevices/" +
                        driveLetter.toLowerCase(Locale.ENGLISH) + ":";
                return relativePath.isEmpty() ? basePath : basePath + "/" + relativePath;
            }
        }

        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String downloadsPath = normalizeFilePath(downloadsDir.getAbsolutePath());
        if (parentPath.equals(downloadsPath) || parentPath.startsWith(downloadsPath + File.separator)) {
            String relativePath = parentPath.substring(downloadsPath.length()).replace(File.separatorChar, '/');
            while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
            String dBase = getContainerWineHome(container) + "/.wine/dosdevices/d:";
            return relativePath.isEmpty() ? dBase : dBase + "/" + relativePath;
        }

        String externalPath = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (parentPath.equals(externalPath) || parentPath.startsWith(externalPath + File.separator)) {
            String relativePath = parentPath.substring(externalPath.length()).replace(File.separatorChar, '/');
            while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
            String dBase = getContainerWineHome(container) + "/.wine/dosdevices/d:";
            return relativePath.isEmpty() ? dBase : dBase + "/" + relativePath;
        }
        return parentPath;
    }

    private void writeDesktopEntry(PrintWriter writer, String name, String execPath, String path, String icon, Container container) {
        writer.println("[Desktop Entry]");
        writer.println("Name=" + name);
        String escapedExecPath = StringUtils.escapeFileDOSPath(execPath);
        String winePrefix = getContainerWineHome(container) + "/.wine";
        writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine " + escapedExecPath);
        writer.println("Type=Application");
        if (path != null && !path.isEmpty()) writer.println("Path=" + path);
        if (icon != null && !icon.isEmpty()) writer.println("Icon=" + icon);
        writer.println("container_id:" + container.id);
    }

    private void runFileDirectly(File file, Container container) {
        try {
            if (!ensureExternalStorageMapped(container, file)) {
                Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_no_free_drive_letter_for_external), Toast.LENGTH_LONG).show();
                return;
            }

            File tempShortcut = new File(requireContext().getCacheDir(), "temp_run.desktop");
            String winePrefix = getContainerWineHome(container) + "/.wine";

            try (PrintWriter writer = new PrintWriter(new FileWriter(tempShortcut))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + file.getName());
                writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine \"" + file.getAbsolutePath() + "\"");
                writer.println("Type=Application");
                writer.println("container_id:" + container.id);
            }

            Intent intent = new Intent();
            intent.setClassName(requireContext().getPackageName(), "com.winlator.cmod.XServerDisplayActivity");
            intent.putExtra("container_id", container.id);
            intent.putExtra("shortcut_path", tempShortcut.getAbsolutePath());
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_error_launching_1_s, e.getMessage()), Toast.LENGTH_LONG).show();
            e.printStackTrace();
        }
    }

    private void createShortcutDirectly(File file, Container container) {
        try {
            if (!ensureExternalStorageMapped(container, file)) {
                Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_no_free_drive_letter_for_external), Toast.LENGTH_LONG).show();
                return;
            }

            String title = GameMetadata.titleForFile(requireContext(), container, file);
            File desktopFile = StoreShortcuts.desktopFor(container, title, file);
            if (desktopFile.isFile()) {
                Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_game_added_to_library), Toast.LENGTH_SHORT).show();
                return;
            }
            String displayName = FileUtils.getBasename(desktopFile.getName());
            String unixPath = file.getAbsolutePath();
            String winePrefix = getContainerWineHome(container) + "/.wine";

            try (PrintWriter writer = new PrintWriter(new FileWriter(desktopFile))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + title.replaceAll("[\\r\\n]+", " "));
                writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine \"" + unixPath + "\"");
                writer.println("Type=Application");
                writer.println("Icon=" + displayName);
                writer.println("container_id:" + container.id);
                writer.println("\n[Extra Data]");
                writer.println(com.winlator.cmod.container.Shortcut.WINE_VERSION + "=" + container.getWineVersion());
            }
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_game_added_to_library), Toast.LENGTH_SHORT).show();
            // Offer the Windows components the game needs (Visual C++, .NET, PhysX…) that the container lacks.
            com.winlator.cmod.ui.components.WindowsComponentsDialog.recommendAfterAdding(requireContext(), container, file);

            File iconDir64 = container.getIconsDir(64);
            if (!iconDir64.exists()) iconDir64.mkdirs();
            File iconDest = new File(iconDir64, displayName + ".png");
            ExeIconExtractor.extractIcon(file, iconDest);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void copyToClipboard(File file, boolean isCut) {
        this.clipboardFile = file;
        this.isCutOperation = isCut;
        if (fabPaste != null) fabPaste.setVisibility(View.VISIBLE);
        Toast.makeText(getContext(), UiStrings.get(isCut ? R.string.l_fm_cut_1_s : R.string.l_fm_copied, file.getName()), Toast.LENGTH_SHORT).show();
    }

    private void startPasteOperation() {
        if (clipboardFile == null || !clipboardFile.exists()) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_nothing_to_paste), Toast.LENGTH_SHORT).show();
            return;
        }

        final File source = clipboardFile;
        File dest = new File(currentDir, source.getName());
        if (dest.exists()) {
            AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
            builder.setTitle(UiStrings.get(R.string.l_fm_file_conflict));
            builder.setMessage(UiStrings.get(R.string.l_fm_the_destination_1_s_already_exists, dest.getName()));
            builder.setPositiveButton(UiStrings.get(R.string.l_fg_replace), (dialog, which) -> {
                deleteRecursive(dest);
                executePaste(source, dest);
            });
            builder.setNeutralButton(UiStrings.get(R.string.l_fm_rename), (dialog, which) ->
                    executePaste(source, getUniqueDestination(currentDir, source.getName())));
            builder.setNegativeButton(UiStrings.get(R.string.l_qm_cancel), null);
            builder.show();
        } else {
            executePaste(source, dest);
        }
    }

    private File getUniqueDestination(File dir, String name) {
        File dest = new File(dir, name);
        if (!dest.exists()) return dest;
        String baseName = name;
        String extension = "";
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            baseName = name.substring(0, dotIndex);
            extension = name.substring(dotIndex);
        }
        int counter = 1;
        while (dest.exists()) {
            dest = new File(dir, baseName + " (" + counter + ")" + extension);
            counter++;
        }
        return dest;
    }

    private void executePaste(File source, File dest) {
        if (isCutOperation && source.renameTo(dest)) {
            Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_moved_instantly), Toast.LENGTH_SHORT).show();
            finishPaste(true);
            return;
        }

        showProgressDialog(isCutOperation ? UiStrings.get(R.string.l_fm_moving) : UiStrings.get(R.string.l_fm_copying));
        isOperationCancelled = false;
        new Thread(() -> {
            try {
                long totalBytes = getFolderSize(source);
                AtomicLong copiedBytes = new AtomicLong(0);
                copyRecursiveWithProgress(source, dest, totalBytes, copiedBytes);
                if (isCutOperation && !isOperationCancelled) {
                    long srcSize = getFolderSize(source);
                    long dstSize = getFolderSize(dest);
                    if (srcSize > 0 && srcSize == dstSize && source.canRead()) deleteRecursive(source);
                    else throw new IOException("Safety Stop: Sizes mismatch (" + srcSize + " vs " + dstSize + ") or source unreadable.");
                }
                new Handler(Looper.getMainLooper()).post(() -> {
                    dismissProgressDialog();
                    if (!isOperationCancelled) {
                        Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_success), Toast.LENGTH_SHORT).show();
                        finishPaste(isCutOperation);
                    } else {
                        Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_cancelled), Toast.LENGTH_SHORT).show();
                        deleteRecursive(dest);
                        loadDirectory(currentDir);
                    }
                });
            } catch (Exception e) {
                final String errorMsg = e.getMessage();
                new Handler(Looper.getMainLooper()).post(() -> {
                    dismissProgressDialog();
                    Toast.makeText(getContext(), UiStrings.get(R.string.l_fm_error_1_s_source_preserved, errorMsg), Toast.LENGTH_LONG).show();
                    deleteRecursive(dest);
                    loadDirectory(currentDir);
                });
            }
        }).start();
    }

    private void finishPaste(boolean clearClipboard) {
        if (clearClipboard) {
            clipboardFile = null;
            if (fabPaste != null) fabPaste.setVisibility(View.GONE);
        }
        loadDirectory(currentDir);
    }

    private void showProgressDialog(String title) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
        builder.setTitle(title);
        builder.setCancelable(false);

        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 40, 50, 20);

        progressPercent = new TextView(getContext());
        progressPercent.setText("0%");
        progressPercent.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        progressPercent.setTextSize(18);
        layout.addView(progressPercent);

        progressBar = new ProgressBar(getContext(), null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(false);
        progressBar.setMax(100);
        layout.addView(progressBar);

        progressText = new TextView(getContext());
        progressText.setText(UiStrings.get(R.string.l_fm_calculating));
        progressText.setPadding(0, 20, 0, 0);
        layout.addView(progressText);

        builder.setView(layout);
        builder.setNegativeButton(UiStrings.get(R.string.l_qm_cancel), (d, w) -> isOperationCancelled = true);
        progressDialog = builder.create();
        progressDialog.show();
    }

    private void dismissProgressDialog() {
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
    }

    private void updateProgress(long current, long total) {
        int percent = total > 0 ? (int) ((current * 100) / total) : 0;
        final String status = formatSize(current) + " / " + formatSize(total);
        new Handler(Looper.getMainLooper()).post(() -> {
            if (progressBar != null) progressBar.setProgress(percent);
            if (progressPercent != null) progressPercent.setText(percent + "%");
            if (progressText != null) progressText.setText(status);
        });
    }

    private long getFolderSize(File file) {
        long size = 0;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) for (File child : files) size += getFolderSize(child);
        } else {
            size = file.length();
        }
        return size;
    }

    private void copyRecursiveWithProgress(File src, File dst, long totalBytes, AtomicLong copiedBytes) throws IOException {
        if (isOperationCancelled) return;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("Failed to create dir: " + dst.getName());
            String[] children = src.list();
            if (children != null) {
                for (String child : children) {
                    copyRecursiveWithProgress(new File(src, child), new File(dst, child), totalBytes, copiedBytes);
                }
            }
        } else {
            copyFileSafe(src, dst, totalBytes, copiedBytes);
        }
    }

    private void copyFileSafe(File source, File dest, long totalBytes, AtomicLong totalCopied) throws IOException {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(dest);
            byte[] buffer = new byte[8192];
            int len;
            long oneMb = 1024 * 1024;

            while ((len = in.read(buffer)) > 0) {
                if (isOperationCancelled) break;
                out.write(buffer, 0, len);
                long oldTotal = totalCopied.get();
                long newTotal = totalCopied.addAndGet(len);
                if ((newTotal / oneMb) > (oldTotal / oneMb)) updateProgress(newTotal, totalBytes);
            }
            out.flush();
            out.getFD().sync();
        } finally {
            if (in != null) in.close();
            if (out != null) out.close();
        }
    }

    private void deleteRecursive(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] children = fileOrDirectory.listFiles();
            if (children != null) for (File child : children) deleteRecursive(child);
        }
        fileOrDirectory.delete();
    }

    private void fileDialog(File file, FileOperation operation) {
        locations.showFileDialog(file, operation, () -> {
            if (getView() != null) loadDirectory(currentDir);
        }, this::refreshOrientation);
    }

    private static FileOperation previewFor(File file) {
        if (file.isDirectory()) return null;
        String ext = extensionOf(file);
        if ("txt".equals(ext)) return FileOperation.EDIT;
        return IMAGES.contains(ext) ? FileOperation.IMAGE : null;
    }

    private static boolean isExecutable(File f) {
        String name = f.getName().toLowerCase(Locale.ENGLISH);
        return name.endsWith(".exe") || name.endsWith(".msi") || name.endsWith(".bat");
    }

    private static final class FileAction {
        final String label;
        final Runnable callback;

        FileAction(int labelRes, Runnable callback) {
            this.label = UiStrings.get(labelRes);
            this.callback = callback;
        }

        @NonNull @Override
        public String toString() {
            return label;
        }
    }

    private void showFileOptions(File file, View anchor, boolean right) {
        Context context = anchor.getContext();
        List<FileAction> actions = new ArrayList<>();
        FileOperation preview = previewFor(file);
        if (preview != null) {
            actions.add(new FileAction(preview == FileOperation.EDIT ? R.string.fm_edit_text : R.string.fm_view_image,
                    () -> fileDialog(file, preview)));
        }
        if (isExecutable(file)) {
            actions.add(new FileAction(R.string.l_fm_run_open,
                    () -> performContainerAction(false, container -> runFileDirectly(file, container))));
            actions.add(new FileAction(R.string.l_fm_add_this_game,
                    () -> performContainerAction(true, container -> createShortcutDirectly(file, container))));
        }
        actions.add(new FileAction(R.string.l_fm_copy, () -> copyToClipboard(file, false)));
        actions.add(new FileAction(R.string.l_fm_cut_move, () -> copyToClipboard(file, true)));
        actions.add(new FileAction(R.string.l_fm_rename, () -> fileDialog(file, FileOperation.RENAME)));
        actions.add(new FileAction(R.string.fm_info, () -> fileDialog(file, FileOperation.INFO)));
        actions.add(new FileAction(R.string.l_set_delete, () -> fileDialog(file, FileOperation.DELETE)));

        GradientDrawable background = roundedBackground(WinlatorLegacyTheme.surface(context));
        background.setStroke(dp(1), WinlatorLegacyTheme.outlineVariant(context));
        int textColor = WinlatorLegacyTheme.onSurface(context);

        ListPopupWindow popup = new ListPopupWindow(context);
        popup.setAnchorView(anchor);
        int inset = Math.min(dp(20), anchor.getWidth() / 8);
        int width = Math.min(dp(260), anchor.getWidth() - 2 * inset);
        popup.setWidth(width);
        popup.setDropDownGravity(android.view.Gravity.LEFT);
        popup.setHorizontalOffset(right ? anchor.getWidth() - width - inset : inset);
        popup.setBackgroundDrawable(background);
        popup.setModal(true);
        popup.setAdapter(new ArrayAdapter<FileAction>(context, android.R.layout.simple_list_item_1, actions) {
            @NonNull @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView text = (TextView) super.getView(position, convertView, parent);
                text.setTextColor(textColor);
                text.setTextSize(16);
                text.setMinHeight(dp(48));
                text.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
                return text;
            }
        });
        popup.setOnItemClickListener((parent, view, position, id) -> {
            popup.dismiss();
            actions.get(position).callback.run();
        });
        popup.show();
    }

    private File getFileIconCacheFile(File file) {
        File cacheDir = new File(requireContext().getCacheDir(), "file-manager-icons");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        String source = normalizeFilePath(file.getAbsolutePath());
        String key = Integer.toHexString(source.hashCode()) + "-" + file.length() + "-" + file.lastModified();
        return new File(cacheDir, key + ".png");
    }

    private void setFallbackFileIcon(ImageView iconView, int drawableRes) {
        iconView.setTag(null);
        iconView.setImageBitmap(null);
        iconView.setImageResource(drawableRes);
        iconView.setImageTintList(ColorStateList.valueOf(WinlatorLegacyTheme.onSurfaceVariant(requireContext())));
    }

    private void bindExecutableIcon(File file, ImageView iconView) {
        final String boundPath = file.getAbsolutePath();
        iconView.setTag(boundPath);
        File cachedIcon = getFileIconCacheFile(file);
        if (cachedIcon.exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(cachedIcon.getAbsolutePath());
            if (bitmap != null) {
                iconView.setImageTintList(null);
                iconView.setImageBitmap(bitmap);
                return;
            }
        }

        // Until (or unless) the program's own icon is read: one picture for all programs.
        iconView.setImageResource(R.drawable.ic_fm_exe);
        iconView.setImageTintList(ColorStateList.valueOf(0xFF5BA8F5));
        if (!file.getName().toLowerCase(Locale.ENGLISH).endsWith(".exe")) return;

        ExeIconExtractor.extractAsync(file, cachedIcon, false, () ->
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!isAdded() || !boundPath.equals(iconView.getTag())) return;
                    Bitmap bitmap = BitmapFactory.decodeFile(cachedIcon.getAbsolutePath());
                    if (bitmap != null) {
                        iconView.setImageTintList(null);
                        iconView.setImageBitmap(bitmap);
                    }
                })
        );
    }

    private static final java.util.Set<String> ARCHIVES = new java.util.HashSet<>(java.util.Arrays.asList(
            "zip", "rar", "7z", "tar", "gz", "tgz", "xz", "txz", "bz2", "tbz2", "zst", "tzst", "lz4", "lzma", "cab"));
    private static final java.util.Set<String> IMAGES = new java.util.HashSet<>(java.util.Arrays.asList(
            "png", "jpg", "jpeg", "webp", "bmp", "gif", "ico", "heic", "heif", "avif"));

    private static String extensionOf(File f) {
        String n = f.getName().toLowerCase(Locale.ENGLISH);
        int dot = n.lastIndexOf('.');
        return dot >= 0 ? n.substring(dot + 1) : "";
    }

    private static int withAlpha(int color, int alpha) {
        return android.graphics.Color.argb(alpha, android.graphics.Color.red(color), android.graphics.Color.green(color), android.graphics.Color.blue(color));
    }

    /**
     * The tile and picture for a row: folders, archives, on-screen controls (.icp), components
     * (.wcp, a chip as for drivers), pictures, programs (their own icon, else one for all
     * programs) and other files, each in its own colour.
     */
    private void bindTypeIcon(File file, FileAdapter.ViewHolder h) {
        android.content.Context c = requireContext();
        int muted = WinlatorLegacyTheme.onSurfaceVariant(c);
        int tileNeutral = WinlatorLegacyTheme.surfaceVariant(c);
        int res;
        int color;   // icon tint, 0 = the drawable's own colours
        int tile;
        String ext = file.isDirectory() ? "" : extensionOf(file);
        if (file.isDirectory()) {
            res = R.drawable.ic_fm_folder; color = WinlatorLegacyTheme.primary(c); tile = withAlpha(WinlatorLegacyTheme.primary(c), 34);
        } else if (isExecutable(file)) {
            if (h.tile != null) h.tile.setBackground(roundedBackground(tileNeutral));
            bindExecutableIcon(file, h.ivIcon);
            return;
        } else if (ext.equals("icp")) {
            res = R.drawable.ic_fm_gamepad; color = 0xFF66BB6A; tile = withAlpha(0xFF66BB6A, 40);
        } else if (ext.equals("wcp")) {
            res = R.drawable.ic_fm_chip; color = 0xFF4FA3F7; tile = withAlpha(0xFF4FA3F7, 40);
        } else if (ARCHIVES.contains(ext)) {
            res = R.drawable.ic_fm_archive; color = 0; tile = withAlpha(0xFFF2A93B, 40);
        } else if (IMAGES.contains(ext)) {
            res = R.drawable.ic_fm_image; color = 0xFFEC6F9B; tile = withAlpha(0xFFEC6F9B, 40);
        } else {
            res = R.drawable.ic_fm_file; color = muted; tile = tileNeutral;
        }
        if (h.tile != null) h.tile.setBackground(roundedBackground(tile));
        h.ivIcon.setTag(null);
        h.ivIcon.setImageBitmap(null);
        h.ivIcon.setImageResource(res);
        h.ivIcon.setImageTintList(color == 0 ? null : ColorStateList.valueOf(color));
    }

    private String modifiedLabel(File file) {
        if (file.lastModified() <= 0) return "";
        return new SimpleDateFormat("MMM d, yyyy  h:mm a", Locale.getDefault()).format(new Date(file.lastModified()));
    }

    private String folderDetails(File file) {
        File[] children = file.listFiles();
        int count = children == null ? 0 : children.length;
        String date = modifiedLabel(file);
        return UiStrings.get(R.string.l_fm_folder_items_1_s, count) + (date.isEmpty() ? "" : "  •  " + date);
    }

    private String fileDetails(File file) {
        String date = modifiedLabel(file);
        return formatSize(file.length()) + (date.isEmpty() ? "" : "  •  " + date);
    }

    private class FileAdapter extends RecyclerView.Adapter<FileAdapter.ViewHolder> {
        private final List<File> files;
        private final File searchDirectory;

        FileAdapter(List<File> files, @Nullable File searchDirectory) {
            this.files = files;
            this.searchDirectory = searchDirectory;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.file_list_item, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            File file = files.get(position);
            holder.tvName.setText(file.getName());
            holder.btMenu.setVisibility(View.GONE);

            View card = holder.itemView.findViewById(R.id.FileRowCard);
            View clickTarget = card != null ? card : holder.itemView;
            holder.right = false;
            View.OnTouchListener side = (v, event) -> {
                if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    holder.right = event.getX() >= v.getWidth() / 2f;
                }
                return false;
            };
            View.OnLongClickListener options = v -> {
                showFileOptions(file, holder.itemView, holder.right);
                return true;
            };
            holder.itemView.setOnTouchListener(side);
            holder.itemView.setOnLongClickListener(options);
            clickTarget.setOnTouchListener(side);
            clickTarget.setOnLongClickListener(options);
            bindTypeIcon(file, holder);
            if (holder.chevron != null) holder.chevron.setVisibility(file.isDirectory() ? View.VISIBLE : View.GONE);
            if (file.isDirectory()) {
                holder.tvDetails.setText(searchDirectory == null ? folderDetails(file) : searchResultLocation(file));
                clickTarget.setOnClickListener(v -> loadDirectory(file));
            } else {
                holder.tvDetails.setText(searchDirectory == null ? fileDetails(file) : searchResultLocation(file));
                clickTarget.setOnClickListener(v -> {
                    FileOperation preview = previewFor(file);
                    if (preview != null) fileDialog(file, preview);
                    else showFileOptions(file, holder.itemView, holder.right);
                });
            }
        }

        private String searchResultLocation(File file) {
            String root = normalizeFilePath(searchDirectory.getAbsolutePath());
            String parent = file.getParent();
            if (parent == null || root.equals(parent)) return searchDirectory.getName();
            return parent.startsWith(root + File.separator) ? parent.substring(root.length() + 1) : parent;
        }

        @Override
        public int getItemCount() {
            return files.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            boolean right;
            final TextView tvName;
            final TextView tvDetails;
            final ImageView ivIcon;
            final ImageView btMenu;
            final ImageView chevron;
            final View tile;

            ViewHolder(View v) {
                super(v);
                tvName = v.findViewById(R.id.TVFileName);
                tvDetails = v.findViewById(R.id.TVFileDetails);
                ivIcon = v.findViewById(R.id.IVIcon);
                btMenu = v.findViewById(R.id.BTFileMenu);
                chevron = v.findViewById(R.id.IVFileChevron);
                tile = v.findViewById(R.id.FileRowIconContainer);
            }
        }
    }

    private String formatSize(long size) {
        if (size < 1024) return size + " B";
        int z = (63 - Long.numberOfLeadingZeros(size)) / 10;
        return String.format(Locale.getDefault(), "%.1f %sB", (double) size / (1L << (z * 10)), " KMGTPE".charAt(z));
    }
}
