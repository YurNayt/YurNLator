package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.ui.settings.AboutComposeDialog;
import com.winlator.cmod.ui.settings.SettingsComposeHost;
import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.format.Formatter;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ProgressBar;
import android.app.NotificationManager;

import androidx.annotation.IntRange;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.winlator.cmod.ui.AppWindowMode;
import androidx.preference.PreferenceManager;

import com.google.android.material.navigation.NavigationView;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.winlator.cmod.FileManagerFragment;
import com.winlator.cmod.R;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.ImageUtils;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.xenvironment.ImageFsInstaller;

import java.io.File;
import java.util.List;

import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

public class MainActivity extends AppCompatActivity implements NavigationView.OnNavigationItemSelectedListener {
    public static final @IntRange(from = 1, to = 19) byte CONTAINER_PATTERN_COMPRESSION_LEVEL = 9;
    public static final int PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 500;
    public static final byte OPEN_FILE_REQUEST_CODE = 2;
    public static final byte EDIT_INPUT_CONTROLS_REQUEST_CODE = 3;
    public static final byte OPEN_DIRECTORY_REQUEST_CODE = 4;
    public static final byte OPEN_IMAGE_REQUEST_CODE = 5;
    private static final String ORIENTATION_MODE_AUTO = "auto";
    private static final String ORIENTATION_MODE_VERTICAL = "vertical";
    private static final String ORIENTATION_MODE_HORIZONTAL = "horizontal";
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private BottomNavigationView bottomNavigation;
    private View mainToolbar;
    public final PreloaderDialog preloaderDialog = new PreloaderDialog(this);
    private boolean editInputControls = false;
    private int selectedProfileId;
    private SharedPreferences sharedPreferences;
    private ContainerManager containerManager;
    private boolean isDarkMode;
    private boolean syncingBottomNavigation;
    private boolean bottomNavigationRequestedVisible = true;
    private boolean librarySearchActive;
    private boolean librarySearchWindowClosing;
    private boolean libraryHandlesIme;
    private Boolean librarySearchLoggedIme;
    private final MutableStateFlow<Integer> librarySystemBottomInset = StateFlowKt.MutableStateFlow(0);
    private boolean orientationLocked;
    private String orientationMode = ORIENTATION_MODE_AUTO;
    /** The tab shown (Library / Containers / Settings / Benchmark). */
    private int currentTop;
    /** Input Controls and File Manager open from a tab (Settings, the Library's "Add"): that tab, else 0. */
    private int subScreenParent;

    @Override
    protected void onResume() {
        super.onResume();
        // "A new version is out": asked at start, then every 30 minutes while in front.
        com.winlator.cmod.ui.settings.UpdateNotice.onResume(this);
    }

    @Override
    protected void onPause() {
        com.winlator.cmod.ui.settings.UpdateNotice.onPause();
        super.onPause();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);

        // Persist the default value on first run so all other components
        // (dialogs, fragments) read the correct value instead of their own default
        if (!sharedPreferences.contains("dark_mode")) {
            sharedPreferences.edit().putBoolean("dark_mode", true).apply();
        }

        isDarkMode = sharedPreferences.getBoolean("dark_mode", true);

        if (isDarkMode) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
            setTheme(R.style.AppTheme_Dark);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
            setTheme(R.style.AppTheme);
        }

        super.onCreate(savedInstanceState);
        // Last crash (also from the game screen), once, with Share / Copy for testers.
        getWindow().getDecorView().post(() -> com.winlator.cmod.core.CrashReports.checkOnLaunch(this));
        updateSystemBars(false);

        if (!sharedPreferences.getBoolean(OnboardingActivity.PREF_ONBOARDING_COMPLETE, false)) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }

        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.cancel(100); // Older builds' idle notification.
        notifications.cancel(-1);  // Older builds' running-container notification.

        boolean isBigPictureModeEnabled = sharedPreferences.getBoolean("enable_big_picture_mode", false);

        if (isBigPictureModeEnabled) {
            Intent intent = new Intent(MainActivity.this, BigPictureActivity.class);
            startActivity(intent);
        }

        setContentView(R.layout.main_activity);
        View windowContent = findViewById(R.id.MainWindowContent);
        AppWindowMode.installContentInsets(windowContent, true, true,
                this::passLibraryImeInsets, librarySystemBottomInset::setValue);
        AppWindowMode.installStatusBarRestoreAfterImeAnimation(getWindow(), windowContent, this::isPortraitLibrary);

        drawerLayout = findViewById(R.id.DrawerLayout);
        navigationView = findViewById(R.id.NavigationView);
        navigationView.setNavigationItemSelectedListener(this);
        navigationView.setBackgroundColor(Color.parseColor("#0B0D12"));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);

        bottomNavigation = findViewById(R.id.BottomNavigation);
        com.winlator.cmod.ui.LandscapeNavRail.setBenchVisible(isBenchmarkTabVisible());
        getSupportFragmentManager().addOnBackStackChangedListener(this::updateNavRail);
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(@NonNull FragmentManager manager, @NonNull Fragment fragment,
                                              @NonNull View view, @Nullable Bundle state) {
                if (fragment.getId() == R.id.FLFragmentContainer) updateNavRail();
            }
        }, false);
        updateNavRail();
        TabSwipeLayout tabArea = findViewById(R.id.FLFragmentContainer);
        tabArea.setOnSwipe(this::swipeTab);
        bottomNavigation.setOnItemSelectedListener(item -> {
            bottomNavigation.postInvalidateOnAnimation();
            if (syncingBottomNavigation) return true;
            int target = tabDestination(item);
            if (target == 0) return false;
            MenuItem destination = navigationView.getMenu().findItem(target);
            navigationView.setCheckedItem(target);
            return onNavigationItemSelected(destination);
        });
        updateStorageFooter();
        updateBenchTab();
        updateContainersTab();
        mainToolbar = findViewById(R.id.Toolbar);
        setSupportActionBar((androidx.appcompat.widget.Toolbar) mainToolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(false);
        }

        setNavigationViewItemTextColor(navigationView, Color.WHITE);

        File winlatorDir = new File(SettingsFragment.DEFAULT_WINLATOR_PATH);
        // The storage folder is "YurNLator". An existing "Winlator" folder is left alone: it may
        // belong to another Winlator installed next to this one (moving it lost that app's files).
        if (!winlatorDir.exists())
            winlatorDir.mkdirs();

        containerManager = new ContainerManager(this);

        Intent intent = getIntent();
        editInputControls = intent.getBooleanExtra("edit_input_controls", false);
        if (editInputControls) {
            selectedProfileId = intent.getIntExtra("selected_profile_id", 0);
            if (actionBar != null) {
                actionBar.setDisplayHomeAsUpEnabled(true);
                actionBar.setHomeAsUpIndicator(R.drawable.ui_ic_back);
            }
            onNavigationItemSelected(navigationView.getMenu().findItem(R.id.main_menu_input_controls));
            navigationView.setCheckedItem(R.id.main_menu_input_controls);
        } else {
            int selectedMenuItemId = intent.getIntExtra("selected_menu_item_id", 0);
            int menuItemId;
            if (selectedMenuItemId > 0) {
                menuItemId = selectedMenuItemId;
            } else {
                List<Shortcut> shortcuts = containerManager.loadShortcuts();
                menuItemId = !areContainersTabsVisible() || (shortcuts != null && !shortcuts.isEmpty())
                        ? R.id.main_menu_shortcuts
                        : R.id.main_menu_containers;
            }

            if (actionBar != null) actionBar.setDisplayHomeAsUpEnabled(false);
            onNavigationItemSelected(navigationView.getMenu().findItem(menuItemId));
            navigationView.setCheckedItem(menuItemId);
            selectBottomDestination(menuItemId);

            ImageFsInstaller.installIfNeeded(this, this::requestAppPermissions);
        }
    }

    private void updateStorageFooter() {
        TextView storageView = findViewById(R.id.TVStorageUsage);
        ProgressBar storageProgress = findViewById(R.id.PBStorageUsage);
        if (storageView == null || storageProgress == null) return;

        File storageRoot = Environment.getExternalStorageDirectory();
        StatFs statFs = new StatFs(storageRoot.getPath());
        long totalBytes = statFs.getTotalBytes();
        long freeBytes = statFs.getAvailableBytes();
        long usedBytes = Math.max(0, totalBytes - freeBytes);
        int usedPercent = totalBytes > 0 ? Math.min(100, Math.round((usedBytes * 100f) / totalBytes)) : 0;

        storageView.setText(Formatter.formatShortFileSize(this, usedBytes) + " / " + Formatter.formatShortFileSize(this, totalBytes));
        storageProgress.setProgress(usedPercent);
    }

    private void showAllFilesAccessDialog() {
        new AlertDialog.Builder(this)
                .setTitle(UiStrings.get(R.string.l_main_all_files_access_required))
                .setMessage(UiStrings.get(R.string.l_main_in_order_to_grant_access_to))
                .setPositiveButton(UiStrings.get(R.string.l_main_okay), (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                })
                .setNegativeButton(UiStrings.get(R.string.l_qm_cancel), null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
                requestAppPermissions();
            else
                finish();
        }
    }

    @Override
    public void onBackPressed() {
        FragmentManager fragmentManager = getSupportFragmentManager();
        Fragment current = fragmentManager.findFragmentById(R.id.FLFragmentContainer);
        if (current instanceof com.winlator.cmod.store.StoresFragment && current.isVisible()
                && ((com.winlator.cmod.store.StoresFragment) current).handleBack()) return;
        if (current instanceof ShortcutsFragment && current.isVisible()
                && ((ShortcutsFragment) current).handleLibraryBack()) return;
        if (current instanceof SettingsFragment && current.isVisible()
                && SettingsComposeHost.handleBack(current.getView())) return;
        // File manager: back goes up a folder (to the drive's root) before leaving the screen.
        if (current instanceof FileManagerFragment && current.isVisible() && ((FileManagerFragment) current).handleBack()) return;
        if (fragmentManager.getBackStackEntryCount() > 0) {
            fragmentManager.popBackStack();
            return;
        }
        if (!editInputControls && subScreenParent != 0) {
            navigateToMainDestination(subScreenParent);
            return;
        }
        if (current instanceof ContainersFragment && current.isVisible()) {
            finish();
            return;
        }
        // Through the tab switch, so the bottom bar / top bar show Containers too.
        if (!editInputControls)
            navigateToMainDestination(areContainersTabsVisible() ? R.id.main_menu_containers : R.id.main_menu_shortcuts);
        else
            super.onBackPressed();
    }

    /** Leaves the file manager / input controls screen to the tab it was opened from. */
    public void leaveSubScreen() {
        if (!editInputControls && subScreenParent != 0) {
            navigateToMainDestination(subScreenParent);
            return;
        }
        if (!editInputControls) navigateToMainDestination(R.id.main_menu_shortcuts);
        else super.onBackPressed();
    }

    private void requestAppPermissions() {
        boolean hasWritePermission = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean hasReadPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean hasManageStoragePermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();

        if (!hasWritePermission || !hasReadPermission) {
            String[] permissions = new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
            ActivityCompat.requestPermissions(this, permissions, PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE);
            return;
        }

        if (!hasManageStoragePermission) {
            showAllFilesAccessDialog();
        }
    }

    public boolean isOrientationLocked() {
        return orientationLocked;
    }

    public boolean isVerticalModeEnabled() {
        return ORIENTATION_MODE_VERTICAL.equals(orientationMode);
    }

    public boolean isHorizontalModeEnabled() {
        return ORIENTATION_MODE_HORIZONTAL.equals(orientationMode);
    }

    public boolean toggleOrientationLock() {
        orientationLocked = !orientationLocked;
        applyOrientationMode();
        return orientationLocked;
    }

    public boolean toggleVerticalMode() {
        orientationMode = isVerticalModeEnabled() ? ORIENTATION_MODE_AUTO : ORIENTATION_MODE_VERTICAL;
        applyOrientationMode();
        return isVerticalModeEnabled();
    }

    public boolean toggleHorizontalMode() {
        orientationMode = isHorizontalModeEnabled() ? ORIENTATION_MODE_AUTO : ORIENTATION_MODE_HORIZONTAL;
        applyOrientationMode();
        return isHorizontalModeEnabled();
    }

    private void applyOrientationMode() {
        switch (orientationMode) {
            case ORIENTATION_MODE_VERTICAL:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                break;
            case ORIENTATION_MODE_HORIZONTAL:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                break;
            default:
                setRequestedOrientation(orientationLocked
                        ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        : ActivityInfo.SCREEN_ORIENTATION_FULL_USER); // follows the phone's rotation lock
                break;
        }
        invalidateOptionsMenu();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        if (menuItem.getItemId() == android.R.id.home) {
            Fragment current = getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer);
            if (current instanceof GameDetailFragment
                    || current instanceof ContainerOverviewFragment
                    || current instanceof ContainerDetailFragment
                    || current instanceof ContainerSectionFragment) {
                onBackPressed();
                return true;
            }
            if (editInputControls) {
                onBackPressed();
                return true;
            }

            return true;
        } else {
            return super.onOptionsItemSelected(menuItem);
        }
    }

    public void toggleDrawer() {
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        FragmentManager fragmentManager = getSupportFragmentManager();
        Fragment current = fragmentManager.findFragmentById(R.id.FLFragmentContainer);
        // Keep the live list on re-selection, but let a tab tap dismiss a detail or editor.
        if (id == currentTop && subScreenParent == 0
                && ((id == R.id.main_menu_shortcuts && current instanceof ShortcutsFragment)
                    || (id == R.id.main_menu_containers && current instanceof ContainersFragment))
                && fragmentManager.getBackStackEntryCount() == 0
                && fragmentManager.findFragmentById(R.id.FLOverlayContainer) == null) {
            drawerLayout.closeDrawer(GravityCompat.START);
            return true;
        }
        setDetailMode(false);
        if (current instanceof com.winlator.cmod.bench.BenchFragment && id != R.id.main_menu_about) {
            if (id == R.id.main_menu_bench) return true;
            ((com.winlator.cmod.bench.BenchFragment) current).leaveBenchmark();
        }
        boolean subScreen = id == R.id.main_menu_input_controls || id == R.id.main_menu_file_manager
                || (id == R.id.main_menu_containers && !areContainersTabsVisible());
        boolean reverse = !subScreen && (subScreenParent != 0 || tabIndex(id) < tabIndex(currentTop));
        if (subScreen) {
            // Opened from a tab: that tab stays the selected one (Settings when nothing else).
            if (!editInputControls) subScreenParent = currentTop != 0 ? currentTop : R.id.main_menu_settings;
        } else if (id != R.id.main_menu_about) {
            currentTop = id;
            subScreenParent = 0;
        }
        selectBottomDestination(subScreen && subScreenParent != 0 ? subScreenParent : id);
        if (fragmentManager.getBackStackEntryCount() > 0) {
            fragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        }


        switch (item.getItemId()) {
            case R.id.main_menu_shortcuts:
                show(new ShortcutsFragment(), reverse);
                break;
            case R.id.main_menu_containers:
                show(new ContainersFragment(), reverse);
                break;
            case R.id.main_menu_input_controls:
                show(InputControlsFragment.newInstance(selectedProfileId), reverse);
                break;
            case R.id.main_menu_file_manager:
                show(new FileManagerFragment(), reverse);
                break;
            case R.id.main_menu_settings:
                show(new SettingsFragment(), reverse);
                break;
            case R.id.main_menu_bench:
                show(new com.winlator.cmod.bench.BenchFragment(), reverse);
                break;
            case R.id.main_menu_stores:
                show(new com.winlator.cmod.store.StoresFragment(), reverse);
                break;
            case R.id.main_menu_about:
                showAboutDialog();
                break;
        }
        return true;
    }


    private static int tabDestination(MenuItem item) {
        if (item.getItemId() == R.id.bottom_nav_library) return R.id.main_menu_shortcuts;
        else if (item.getItemId() == R.id.bottom_nav_stores) return R.id.main_menu_stores;
        else if (item.getItemId() == R.id.bottom_nav_containers) return R.id.main_menu_containers;
        else if (item.getItemId() == R.id.bottom_nav_settings) return R.id.main_menu_settings;
        else if (item.getItemId() == R.id.bottom_nav_bench) return R.id.main_menu_bench;
        return 0;
    }

    private int tabIndex(int id) {
        android.view.Menu menu = bottomNavigation.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            if (tabDestination(menu.getItem(i)) == id) return i;
        }
        return -1;
    }

    private Runnable swipeTab(int direction) {
        FragmentManager fm = getSupportFragmentManager();
        if (editInputControls || subScreenParent != 0 || librarySearchActive || fm.isStateSaved()
                || fm.getBackStackEntryCount() != 0 || fm.findFragmentById(R.id.FLOverlayContainer) != null) return null;
        Fragment screen = fm.findFragmentById(R.id.FLFragmentContainer);
        if (screen instanceof SettingsFragment && !SettingsComposeHost.isHome(screen.getView())) return null;
        if (screen instanceof com.winlator.cmod.store.StoresFragment
                && !((com.winlator.cmod.store.StoresFragment) screen).isPicker()) return null;
        if (screen instanceof com.winlator.cmod.bench.BenchFragment
                && !((com.winlator.cmod.bench.BenchFragment) screen).canSwipeAway()) return null;
        android.view.Menu menu = bottomNavigation.getMenu();
        int index = tabIndex(currentTop);
        if (index < 0) return null;
        for (int i = index + direction; i >= 0 && i < menu.size(); i += direction) {
            MenuItem item = menu.getItem(i);
            if (item.isVisible() && item.isEnabled()) {
                return () -> navigateToMainDestination(tabDestination(item));
            }
        }
        return null;
    }

    private void selectBottomDestination(int menuItemId) {
        com.winlator.cmod.ui.LandscapeNavRail.select(menuItemId);
        if (bottomNavigation == null) return;
        int bottomId = 0;
        if (menuItemId == R.id.main_menu_shortcuts) bottomId = R.id.bottom_nav_library;
        else if (menuItemId == R.id.main_menu_stores) bottomId = R.id.bottom_nav_stores;
        else if (menuItemId == R.id.main_menu_containers) bottomId = R.id.bottom_nav_containers;
        else if (menuItemId == R.id.main_menu_settings) bottomId = R.id.bottom_nav_settings;
        else if (menuItemId == R.id.main_menu_bench) bottomId = R.id.bottom_nav_bench;
        if (bottomId != 0 && bottomNavigation.getSelectedItemId() != bottomId) {
            syncingBottomNavigation = true;
            bottomNavigation.setSelectedItemId(bottomId);
            syncingBottomNavigation = false;
        }
    }

    /** The tab to show as selected (for a sub-screen: the tab it was opened from). */
    public int getSelectedDestination() {
        return subScreenParent != 0 ? subScreenParent : currentTop;
    }

    public boolean areContainersTabsVisible() {
        return sharedPreferences.getBoolean("show_containers_tab", true);
    }

    public void setContainersTabsVisible(boolean visible) {
        sharedPreferences.edit().putBoolean("show_containers_tab", visible).apply();
        updateContainersTab();
    }

    private void updateContainersTab() {
        boolean visible = areContainersTabsVisible();
        bottomNavigation.getMenu().findItem(R.id.bottom_nav_containers).setVisible(visible);
        navigationView.getMenu().findItem(R.id.main_menu_containers).setVisible(visible);
        com.winlator.cmod.ui.LandscapeNavRail.setContainersVisible(visible);
    }

    public boolean isBenchmarkTabVisible() {
        return sharedPreferences.getBoolean("yurn_bundle_finder", false);
    }

    public void setBenchmarkTabVisible(boolean visible) {
        sharedPreferences.edit().putBoolean("yurn_bundle_finder", visible).apply();
        updateBenchTab();
    }

    private void updateBenchTab() {
        if (bottomNavigation == null) return;
        MenuItem item = bottomNavigation.getMenu().findItem(R.id.bottom_nav_bench);
        if (item != null) item.setVisible(isBenchmarkTabVisible());
        com.winlator.cmod.ui.LandscapeNavRail.setBenchVisible(isBenchmarkTabVisible());
    }

    private boolean navRailInstalled;
    private boolean libraryArtworkBehindRail;

    public void setLibraryArtworkBehindRail(boolean enabled) {
        if (libraryArtworkBehindRail == enabled) return;
        libraryArtworkBehindRail = enabled;
        updateNavRail();
    }

    /** Landscape: the tabs as a bar on the right (the bottom bar is hidden there). */
    private void updateNavRail() {
        View rail = findViewById(R.id.LandscapeNavRail);
        if (rail == null) return;
        boolean landscape = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        FragmentManager fragments = getSupportFragmentManager();
        Fragment current = fragments.findFragmentById(R.id.FLFragmentContainer);
        Fragment overlay = fragments.findFragmentById(R.id.FLOverlayContainer);
        if (hidesMainToolbar(current)) setMainToolbarVisible(false);
        boolean passIme = current instanceof ShortcutsFragment && overlay == null;
        if (libraryHandlesIme != passIme) {
            libraryHandlesIme = passIme;
            ViewCompat.requestApplyInsets(findViewById(R.id.MainWindowContent));
        }
        boolean tabArtwork = (current instanceof GameDetailFragment && current.isAdded())
                || (libraryArtworkBehindRail && current instanceof ShortcutsFragment);
        boolean onArtwork = landscape && (overlay == null ? tabArtwork
                : overlay instanceof GameDetailFragment && overlay.isAdded());
        com.winlator.cmod.ui.LandscapeNavRail.setOnArtwork(onArtwork);
        if (landscape) setBottomNavigationVisible(false);
        // Composed the first time it's needed: nothing of it runs in portrait.
        if (landscape && !navRailInstalled && rail instanceof androidx.compose.ui.platform.ComposeView) {
            navRailInstalled = true;
            com.winlator.cmod.ui.LandscapeNavRail.install(this, (androidx.compose.ui.platform.ComposeView) rail);
        }
        rail.setVisibility(landscape ? View.VISIBLE : View.GONE);
        // The slides travel 100% of the parent. Keep it full-width so the outgoing artwork
        // clears the entire screen, and reserve rail space only on the incoming tab itself.
        View tab = current != null ? current.getView() : null;
        if (tab != null && tab.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
            android.view.ViewGroup.MarginLayoutParams lp = (android.view.ViewGroup.MarginLayoutParams) tab.getLayoutParams();
            int end = landscape && !tabArtwork
                    ? getResources().getDimensionPixelSize(R.dimen.landscape_navigation_width) : 0;
            if (lp.getMarginEnd() != end) {
                lp.setMarginEnd(end);
                tab.setLayoutParams(lp);
            }
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateNavRail();
        View content = findViewById(R.id.MainWindowContent);
        if (content != null) ViewCompat.requestApplyInsets(content);
    }

    public void setBottomNavigationVisible(boolean visible) {
        bottomNavigationRequestedVisible = visible;
        WindowInsetsCompat insets = isPortraitLibrary()
                ? ViewCompat.getRootWindowInsets(getWindow().getDecorView()) : null;
        applyBottomNavigationVisibility(insets != null && insets.isVisible(WindowInsetsCompat.Type.ime()));
    }

    private boolean isPortraitLibrary() {
        return libraryHandlesIme && getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_PORTRAIT;
    }

    private void applyBottomNavigationVisibility(boolean hideForLibraryIme) {
        boolean landscape = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (bottomNavigation != null) {
            boolean visible = bottomNavigationRequestedVisible && !landscape && !hideForLibraryIme;
            bottomNavigation.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /** Screens that use the full content area in portrait. */
    private static boolean hidesMainToolbar(Fragment f) {
        return f instanceof ShortcutsFragment || f instanceof ContainersFragment || f instanceof SettingsFragment
                || f instanceof InputControlsFragment || f instanceof com.winlator.cmod.store.StoresFragment
                || f instanceof com.winlator.cmod.bench.BenchFragment || f instanceof FileManagerFragment;
    }

    public void setMainToolbarVisible(boolean visible) {
        // The previous screen can try to restore the bar when its composition is disposed.
        if (visible && hidesMainToolbar(getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer))) {
            visible = false;
        }
        if (mainToolbar != null) mainToolbar.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    public void navigateToMainDestination(int menuItemId) {
        if (navigationView == null) return;
        MenuItem destination = navigationView.getMenu().findItem(menuItemId);
        if (destination == null) return;
        navigationView.setCheckedItem(menuItemId);
        onNavigationItemSelected(destination);
    }

    public void setInterfaceFullscreen(boolean enabled) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .edit().putBoolean(AppWindowMode.FULLSCREEN, enabled).apply();
        updateSystemBars(false);
    }

    private void updateSystemBars(boolean deferStatusBarHide) {
        AppWindowMode.applyEdgeToEdge(getWindow(), deferStatusBarHide);
        View content = findViewById(R.id.MainWindowContent);
        if (content != null) ViewCompat.requestApplyInsets(content);
    }

    public void setLibrarySearchActive(boolean active) {
        if (librarySearchActive == active) return;
        librarySearchActive = active;
        librarySearchWindowClosing = !active;
        View decor = getWindow().getDecorView();
        if (active) AppWindowMode.reapplyStatusBarHiding(getWindow());
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(decor);
        if (BuildConfig.DEV_FEATURES) {
            if (active) librarySearchLoggedIme = insets == null ? null : isImeVisible(insets);
            String event = active ? "enter" : "exit";
            logLibrarySearchWindow(event, insets);
            OneShotPreDrawListener.add(decor, () -> {
                if (librarySearchActive == active) {
                    logLibrarySearchWindow(event + "-frame", ViewCompat.getRootWindowInsets(decor));
                }
            });
        }
        if (!active) finishLibrarySearchWindow();
        View content = findViewById(R.id.MainWindowContent);
        if (content != null) ViewCompat.requestApplyInsets(content);
    }

    public StateFlow<Integer> getLibrarySystemBottomInset() {
        return librarySystemBottomInset;
    }

    private boolean passLibraryImeInsets(WindowInsetsCompat insets) {
        boolean imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime());
        if (isPortraitLibrary()) applyBottomNavigationVisibility(imeVisible);
        if (BuildConfig.DEV_FEATURES && (librarySearchActive || librarySearchLoggedIme != null)) {
            boolean loggedImeVisible = isImeVisible(insets);
            if (librarySearchLoggedIme == null || librarySearchLoggedIme != loggedImeVisible) {
                librarySearchLoggedIme = loggedImeVisible;
                logLibrarySearchWindow(loggedImeVisible ? "ime-shown" : "ime-hidden", insets);
            }
        }
        if (librarySearchActive && libraryHandlesIme && !imeVisible) {
            Fragment current = getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer);
            if (current instanceof ShortcutsFragment) ((ShortcutsFragment) current).onLibrarySearchImeHidden();
        }
        if (librarySearchWindowClosing && !isImeVisible(insets)) {
            getWindow().getDecorView().post(this::finishLibrarySearchWindow);
        }
        return libraryHandlesIme;
    }

    private void finishLibrarySearchWindow() {
        if (!librarySearchWindowClosing) return;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(getWindow().getDecorView());
        if (isImeVisible(insets)) return;
        librarySearchWindowClosing = false;
        if (BuildConfig.DEV_FEATURES && Boolean.TRUE.equals(librarySearchLoggedIme)) {
            logLibrarySearchWindow("ime-hidden", insets);
        }
        librarySearchLoggedIme = null;
        AppWindowMode.reapplyStatusBarHiding(getWindow());
        if (BuildConfig.DEV_FEATURES) logLibrarySearchWindow("exit-settled", insets);
    }

    private void logLibrarySearchWindow(String event, WindowInsetsCompat insets) {
        int status = WindowInsetsCompat.Type.statusBars();
        int ime = WindowInsetsCompat.Type.ime();
        int cutout = WindowInsetsCompat.Type.displayCutout();
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer);
        View libraryRoot = current instanceof ShortcutsFragment ? current.getView() : null;
        WindowManager.LayoutParams attrs = getWindow().getAttributes();
        String geometry = insets == null ? "insets=unavailable"
                : "statusBars=" + insets.getInsets(status)
                + ", statusBarsVisible=" + insets.isVisible(status)
                + ", statusBarsIgnoringVisibility=" + insets.getInsetsIgnoringVisibility(status)
                + ", ime=" + insets.getInsets(ime) + ", imeVisible=" + isImeVisible(insets)
                + ", cutout=" + insets.getInsets(cutout)
                + ", cutoutIgnoringVisibility=" + insets.getInsetsIgnoringVisibility(cutout);
        Log.d("LibrarySearchWindow", event + " searchActive=" + librarySearchActive + " " + geometry
                + ", libraryRoot=" + describeLibrarySearchView(libraryRoot)
                + ", MainWindowViewport=" + describeLibrarySearchView(findViewById(R.id.MainWindowContent))
                + ", flags=0x" + Integer.toHexString(attrs.flags)
                + ", FLAG_FULLSCREEN=" + ((attrs.flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0)
                + ", softInputMode=0x" + Integer.toHexString(attrs.softInputMode));
    }

    private static String describeLibrarySearchView(View view) {
        if (view == null) return "unavailable";
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return "[top=" + view.getTop() + ", translationY=" + view.getTranslationY()
                + ", screenY=" + location[1] + ", height=" + view.getHeight() + "]";
    }

    private static boolean isImeVisible(WindowInsetsCompat insets) {
        int ime = WindowInsetsCompat.Type.ime();
        return insets != null && (insets.isVisible(ime) || insets.getInsets(ime).bottom > 0);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) updateSystemBars(isPortraitLibrary());
    }

    public void setDetailMode(boolean detail) {
        // Landscape screens use their own top bar: showing the bottom bar here made it flash
        // for a frame on every tab switch.
        boolean landscape = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        setBottomNavigationVisible(!detail && !landscape);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(detail);
            if (detail) actionBar.setHomeAsUpIndicator(R.drawable.ui_ic_back);
        }
    }

    private void show(Fragment fragment, boolean reverse) {
        FragmentManager fragmentManager = getSupportFragmentManager();
        if (isFinishing() || fragmentManager.isStateSaved()) return;
        if (mainToolbar != null && getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            mainToolbar.setVisibility(hidesMainToolbar(fragment) ? View.GONE : View.VISIBLE);
        }
        Fragment current = fragmentManager.findFragmentById(R.id.FLFragmentContainer);
        androidx.fragment.app.FragmentTransaction transaction = fragmentManager.beginTransaction().setReorderingAllowed(true);
        if (current != null && current.getClass() != fragment.getClass() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            boolean fromLeft = reverse ^ (bottomNavigation.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
            transaction.setCustomAnimations(fromLeft ? R.anim.tab_enter_left : R.anim.tab_enter_right,
                    fromLeft ? R.anim.tab_exit_right : R.anim.tab_exit_left);
        }
        transaction.replace(R.id.FLFragmentContainer, fragment).commitNow();
        drawerLayout.closeDrawer(GravityCompat.START);
    }

    public void showAboutDialog() {
        AboutComposeDialog.show(this);
    }

    private void setNavigationViewItemTextColor(NavigationView navigationView, int color) {
        for (int i = 0; i < navigationView.getMenu().size(); i++) {
            MenuItem menuItem = navigationView.getMenu().getItem(i);
            setMenuItemTextColor(menuItem, color);

            if (menuItem.hasSubMenu()) {
                for (int j = 0; j < menuItem.getSubMenu().size(); j++) {
                    MenuItem subMenuItem = menuItem.getSubMenu().getItem(j);
                    setMenuItemTextColor(subMenuItem, color);
                }
            }
        }
    }

    private void setMenuItemTextColor(MenuItem menuItem, int color) {
        SpannableString spanString = new SpannableString(menuItem.getTitle());
        spanString.setSpan(new ForegroundColorSpan(color), 0, spanString.length(), 0);
        menuItem.setTitle(spanString);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == OPEN_IMAGE_REQUEST_CODE && resultCode == RESULT_OK) {
            Bitmap bitmap = ImageUtils.getBitmapFromUri(this, data.getData(), 1280);
            if (bitmap == null) return;
            File userWallpaperFile = WineThemeManager.getUserWallpaperFile(this);
            ImageUtils.save(bitmap, userWallpaperFile, Bitmap.CompressFormat.PNG, 100);
        }
    }

    /**
     * Top bar icons in the theme's colour. The fragments' icons are drawn light (for the dark
     * themes) and the menu is rebuilt on every tab switch, after the theme tinted the old one:
     * in the white theme they were nearly invisible.
     */
    @Override
    public boolean onPrepareOptionsMenu(android.view.Menu menu) {
        boolean shown = super.onPrepareOptionsMenu(menu);
        int color = com.winlator.cmod.ui.theme.ThemeColors.onSurface(this);
        for (int i = 0; i < menu.size(); i++) {
            android.view.MenuItem item = menu.getItem(i);
            if (item.getIcon() != null) item.setIcon(item.getIcon().mutate());
            if (item.getIcon() != null) item.getIcon().setTint(color);
        }
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.Toolbar);
        if (toolbar != null && toolbar.getOverflowIcon() != null) toolbar.getOverflowIcon().mutate().setTint(color);
        return shown;
    }
}
