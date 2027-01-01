package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.R;
import com.winlator.cmod.ui.quickmenu.QuickMenuHost;
import com.winlator.cmod.winhandler.GyroInput;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.components.ComponentExecInstaller;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.DebugDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRequestHandler;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.midi.MidiHandler;
import com.winlator.cmod.session.DxWrapperFiles;
import com.winlator.cmod.session.RendererSetup;
import com.winlator.cmod.widget.FrameRating;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.TouchpadView;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.widget.VulkanXServerView;
import com.winlator.cmod.widget.NativeX11View;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.TaskManagerSidebar;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.XEnvironment;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;

import java.io.File;
import java.util.HashMap;
import java.util.concurrent.Executors;

public class XServerDisplayActivity extends AppCompatActivity {

    XServerRendererView xServerView;
    InputControlsView inputControlsView;
    TouchpadView touchpadView;
    XEnvironment environment;
    DrawerLayout drawerLayout;
    /** The drawer's dim (DrawerLayout's default 0x99000000); the quick menu's swipe fades it. */
    static final int DRAWER_SCRIM_ALPHA = 0x99;
    private ContainerManager containerManager;
    private boolean containerActivated;
    private com.winlator.cmod.session.WineSessionLease sessionLease;
    private final Object preparationLifecycleLock = new Object();
    private Thread preparationThread;
    private boolean preparationInProgress;
    private boolean deactivateAfterPreparation;
    protected Container container;
    XServer xServer;
    InputControlsManager inputControlsManager;
    ImageFs imageFs;
    private com.winlator.cmod.bench.BenchOverlay benchOverlay;
    private volatile Thread benchWatchdog;
    private final java.util.concurrent.atomic.AtomicBoolean gpuDeviceError = new java.util.concurrent.atomic.AtomicBoolean();
    private final com.winlator.cmod.session.GpuWatchdog gpuWatchdog = new com.winlator.cmod.session.GpuWatchdog();
    private volatile boolean gpuMonitoringEnded;
    private final com.winlator.cmod.session.DesktopStartup desktopStartup = new com.winlator.cmod.session.DesktopStartup();
    volatile com.winlator.cmod.session.ShaderSession shaderSession;

    private boolean isSyntheticBenchmark() {
        return getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false)
            && getIntent().getIntExtra(com.winlator.cmod.bench.Bench.EXTRA_GAME_MEASURE, 0) == 0;
    }

    private void updateBenchmarkBounds() {
        int width = xServer.screenInfo.width;
        int height = xServer.screenInfo.height;
        if (!waylandMode && xServer.displayMode != null) {
            width = xServer.displayMode.getWidth();
            height = xServer.displayMode.getHeight();
        }
        benchOverlay.sceneBounds(width, height, scaling.mode() != 0);
    }

    /** The performance HUD: style, our HUD and Bannerlator's styles (session/HudController). */
    final com.winlator.cmod.session.HudController hud = new com.winlator.cmod.session.HudController(
            new com.winlator.cmod.session.HudController.Host() {
                @Override public android.app.Activity activity() { return XServerDisplayActivity.this; }
                @Override public Container container() { return container; }
                @Override public Shortcut shortcut() { return shortcut; }
                @Override public FrameLayout root() { return findViewById(R.id.FLXServerDisplay); }
                @Override public XServerRendererView renderer() { return xServerView; }
                @Override public boolean wayland() { return waylandMode; }
                @Override public java.util.function.Supplier<float[]> compositorFrameGen() { return XServerDisplayActivity.this::waylandFrameGenStats; }
                @Override public com.winlator.cmod.session.HudWindowTracker tracker() { return hudTracker; }
                @Override public File imageFsRoot() { return imageFs.getRootDir(); }
                @Override public boolean mangoHudLog() { return preferences.getBoolean("mangohud_log", false); }
                @Override public boolean mangoHudPreload() {
                    // The game's own "Keep MangoHud ready", else the container's (settings of both).
                    String own = shortcut != null ? shortcut.getExtra("mangohudPreload", "") : "";
                    if (!own.isEmpty()) return own.equals("1");
                    return container != null && container.getExtra("mangohudPreload", "0").equals("1");
                }
            });
    Runnable editInputControlsCallback;
    Shortcut shortcut;
    /** Resolved launch settings (shortcut over container), see session/LaunchConfig. */
    com.winlator.cmod.session.LaunchConfig launchConfig;
    /** Wayland display backend for this session (session/WaylandSession). */
    boolean waylandMode = false;
    com.winlator.cmod.session.WaylandSession waylandSession;
    /** The Vulkan driver the game reported at start (DriverSniffer); null until then. */
    volatile String actualDriver;
    /** From the game's log: "VKD3D 3.1 · DX12" (HUD + session info). */
    volatile String actualApi;
    /** Full DXVK build from its banner: "3.1.1-1-gplasync-arm64ec". */
    volatile String dxvkBuild;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    HashMap<String, String> graphicsDriverConfig;
    private String surfaceFormat;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    WineInfo wineInfo;
    private String wineVersion;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    WinHandler winHandler;
    /** Performance controls of this game (session/PerfSession). */
    com.winlator.cmod.session.PerfSession perf;
    /** Ends the session when the game's programs are gone (session/GameExitWatcher). */
    private com.winlator.cmod.session.GameExitWatcher gameExitWatcher;
    TaskManagerSidebar taskManagerSidebar;
    WineRequestHandler wineRequestHandler;
    float globalCursorSpeed = 1.0f;
    final com.winlator.cmod.ui.ingame.Magnifier magnifier = new com.winlator.cmod.ui.ingame.Magnifier();
    /** Fit / fullscreen / soft stretch (session/ScreenScaling). */
    final com.winlator.cmod.session.ScreenScaling scaling = new com.winlator.cmod.session.ScreenScaling(
            () -> xServerView, () -> touchpadView, () -> waylandSession);
    DebugDialog debugDialog;
    private java.lang.Process systemLogcat;
    private java.lang.Process panvkLogcat;
    private java.lang.Process xplusLogcat;
    private com.winlator.cmod.session.SessionLogs sessionLogs;
    /** CPU cores of the game's processes (session/CpuAffinity). */
    com.winlator.cmod.session.CpuAffinity cpuAffinity = com.winlator.cmod.session.CpuAffinity.none();
    /** Which X window the HUD counts frames of (session/HudWindowTracker). */
    final com.winlator.cmod.session.HudWindowTracker hudTracker =
            new com.winlator.cmod.session.HudWindowTracker(new com.winlator.cmod.session.HudWindowTracker.Host() {
                @Override public WinlatorHUD modernHud() { return hud.modern(); }
                @Override public FrameRating classicHud() { return null; }
                @Override public XServerRendererView renderer() { return xServerView; }
                @Override public void runOnUi(Runnable r) { runOnUiThread(r); }
            });
    boolean cursorLock;
    private final float[] xform = XForm.getInstance();
    private ContentsManager contentsManager;
    MidiHandler midiHandler;
    private String midiSoundFont = "";
    private String lc_all = "";
    private String vkbasaltConfig = "";
    PreloaderDialog preloaderDialog = null;
    private Runnable configChangedCallback = null;
    boolean isPaused = false;
    boolean isRelativeMouseMovement = false;
    boolean isMouseDisabled = false;
    private boolean simulateTouchScreen = false;

    /** Play time and launch count of the game (session/Playtime). */
    com.winlator.cmod.session.Playtime playtime;

    private Handler timeoutHandler = new Handler(Looper.getMainLooper());
    com.winlator.cmod.ui.ingame.TouchControls touchControls;
    com.winlator.cmod.ui.ingame.LayoutSwitcher layoutSwitcher;

    private volatile GuestProgramLauncherComponent guestProgramLauncherComponent;
    private EnvVars overrideEnvVars;

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (configChangedCallback != null) {
            configChangedCallback.run();
            configChangedCallback = null;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false)
                && !com.winlator.cmod.bench.Bench.INSTANCE.ownsPendingRun(this)) {
            finish();
            return;
        }
        // YurNLator base, part 9: the start of the game screen in named stages.
        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        // Android only lets a window opt IN to HWUI. The manifest opts this activity
        // out so we can bypass RenderThread fence stalls without changing the game's SurfaceView.
        if (!preferences.getBoolean("software_session_ui", false)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        }
        setupWindow();
        try {
            sessionLease = com.winlator.cmod.session.WineSessionLease.acquire(getFilesDir());
        } catch (java.io.IOException e) {
            Log.e("XServerDisplayActivity", "Cannot lock the Wine session", e);
        }
        if (sessionLease == null) {
            Toast.makeText(this, R.string.wine_session_busy, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        setupScreenHelpers();
        setupDrawer();
        imageFs = ImageFs.find(this);
        File devInputDir = resetInputDevices();
        setupInput(devInputDir);

        if (!resolveContainerAndShortcut()) return;

        sessionLogs = com.winlator.cmod.session.SessionLogs.resolve(preferences, shortcut);
        boolean enableLogs = sessionLogs.getEnabled();
        if (sessionLogs.getSystem()) {
            systemLogcat = com.winlator.cmod.session.SystemSessionLog.start(this, sessionLogs.logcatLevel());
        }
        sidebar.wire(enableLogs);
        quickMenuLogs = enableLogs;
        androidx.compose.ui.platform.ComposeView quickMenuView = findViewById(R.id.QuickMenuCompose);
        if (quickMenuView != null) QuickMenuHost.attach(quickMenuView, quickMenuBridge);

        // Settings of this launch: the game's own where set, else the container's (session/LaunchConfig).
        launchConfig = com.winlator.cmod.session.LaunchConfig.resolve(container, shortcut);
        final com.winlator.cmod.session.LaunchConfig lc = launchConfig;
        if (!resolveWine(lc)) return;

        cpuAffinity = com.winlator.cmod.session.CpuAffinity.of(lc);
        // Performance controls (quick menu › Performance): big cores go into the affinity now,
        // the rest applies once the game starts; all of it is put back at exit.
        perf = new com.winlator.cmod.session.PerfSession(this, container, shortcut, () -> cpuAffinity, () -> winHandler);
        perf.prepareLaunch();

        setupLogCallbacks(enableLogs, lc);
        applyLaunchConfig(lc);
        boolean removeLoadingBarWhenBootingGames = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        if (!removeLoadingBarWhenBootingGames) preloaderDialog.show(R.string.starting_up);

        inputControlsManager = new InputControlsManager(this);
        createXServer(lc.getScreenSize());
        // The container's MIDI sound font is loaded in the background.
        com.winlator.cmod.session.SessionServices.loadMidi(this, midiSoundFont, h -> midiHandler = h);


        Runnable runnable = () -> {
            setupUI();
            if (!isSyntheticBenchmark()) {
                layoutSwitcher.select(lc.getControlsProfileId(), true, 0);
            }
            // Populate the legacy spinner from the restored member, never from an empty view.
            sidebar.setupInput();
            // A gamepad connected before the game started: its notice now, and the on-screen
            // buttons step aside (once the controls above are in place).
            timeoutHandler.postDelayed(() -> { if (winHandler != null) winHandler.announceConnectedPads(); }, 600);
            Thread preparation = new Thread(() -> {
                try (com.winlator.cmod.session.ContainerPreparationLocks.Lease ignored =
                             com.winlator.cmod.session.ContainerPreparationLocks.acquire(container.id)) {
                    checkPreparationInterrupted();
                    // Fresh launches only. Resuming a paused game never reaches this worker.
                    if (!com.winlator.cmod.session.WineShutdown.sweep(imageFs.getRootDir(), 1500)) {
                        throw new java.io.IOException("Previous Wine session is still running");
                    }
                    checkPreparationInterrupted();
                    com.winlator.cmod.session.ShaderSession.beforeLaunch();
                    if (!reloadContainerStateForPreparation()) {
                        runOnUiThread(() -> {
                            Toast.makeText(this, R.string.l_sc_prefix_setup_failed, Toast.LENGTH_LONG).show();
                            finish();
                        });
                        return;
                    }
                    firstTimeBoot = container.getExtra("imgVersion").isEmpty();
                    if (!containerManager.prepareWineRuntime(container, wineVersion, wineInfo, contentsManager)) {
                        runOnUiThread(() -> {
                            Toast.makeText(this, UiStrings.get(R.string.l_sc_runtime_prepare_failed, wineVersion), Toast.LENGTH_LONG).show();
                            finish();
                        });
                        return;
                    }
                    checkPreparationInterrupted();
                    if (!setupWineSystemFiles()) {
                        runOnUiThread(() -> {
                            Toast.makeText(this, R.string.l_sc_prefix_setup_failed, Toast.LENGTH_LONG).show();
                            finish();
                        });
                        return;
                    }
                    checkPreparationInterrupted();
                    extractGraphicsDriverFiles();
                    changeWineAudioDriver();
                    com.winlator.cmod.session.MediaDecoder.applyRegistry(
                            new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg"), container, shortcut);
                    com.winlator.cmod.session.RefreshRate.applyWineModeEmulation(imageFs, wineInfo);
                    // A game from the Steam library: its newer cloud saves and its achievements, before it starts.
                    try { com.winlator.cmod.session.AdminRun.beforeLaunch(container, shortcut,
                            getIntent().getBooleanExtra(com.winlator.cmod.session.AdminRun.EXTRA, false)); }
                    catch (Throwable t) { android.util.Log.w("AdminRun", "before launch", t); }
                    try { com.winlator.cmod.store.steam.SteamInstallScript.beforeLaunch(this, container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("SteamInstallScript", "before launch", t); }
                    try { com.winlator.cmod.session.LauncherFixes.apply(container); }
                    catch (Throwable t) { android.util.Log.w("LauncherFixes", "before launch", t); }
                    try { com.winlator.cmod.session.UbisoftGames.beforeLaunch(this, container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("UbisoftGames", "before launch", t); }
                    try { com.winlator.cmod.session.ProgramDllOverrides.beforeLaunch(container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("ProgramDllOverrides", "before launch", t); }
                    try { com.winlator.cmod.session.GameLanguage.beforeLaunch(container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("GameLanguage", "before launch", t); }
                    try { com.winlator.cmod.store.epic.EpicLaunch.beforeLaunch(this, shortcut); }
                    catch (Throwable t) { android.util.Log.w("EpicLaunch", "before launch", t); }
                    try { com.winlator.cmod.store.epic.EpicSync.beforeLaunch(this, container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("EpicSync", "before launch", t); }
                    try { com.winlator.cmod.store.steam.SteamSync.beforeLaunch(this, container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("SteamSync", "before launch", t); }
                    // "In game" on the Steam profile, and a card for each achievement earned in the game.
                    try { com.winlator.cmod.store.steam.SteamPlaying.start(this, shortcut); }
                    catch (Throwable t) { android.util.Log.w("SteamPlaying", "start", t); }
                    try { com.winlator.cmod.store.steam.AchievementWatcher.start(this, findViewById(R.id.FLXServerDisplay), container, shortcut); }
                    catch (Throwable t) { android.util.Log.w("AchievementWatcher", "start", t); }
                    try { com.winlator.cmod.store.epic.EpicAchievements.start(this, findViewById(R.id.FLXServerDisplay), shortcut); }
                    catch (Throwable t) { android.util.Log.w("EpicAchievements", "start", t); }
                    checkPreparationInterrupted();
                    setupXEnvironment();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    android.util.Log.i("XServerDisplayActivity", "Container preparation wait interrupted for " + container.id);
                    if (!gpuDeviceError.get()) runOnUiThread(this::finish);
                } catch (Exception e) {
                    android.util.Log.e("XServerDisplayActivity", "Container preparation failed for " + container.id, e);
                    runOnUiThread(() -> {
                        int message = e instanceof com.winlator.cmod.session.WineShutdown.ScanUnavailable
                                ? R.string.wine_scan_failed : R.string.l_sc_prefix_setup_failed;
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                        finish();
                    });
                } finally {
                    finishContainerPreparation();
                }
            }, "ContainerPrep-" + container.id);
            synchronized (preparationLifecycleLock) {
                preparationThread = preparation;
                preparationInProgress = true;
            }
            try {
                preparation.start();
            } catch (RuntimeException e) {
                finishContainerPreparation();
                android.util.Log.e("XServerDisplayActivity", "Could not start container preparation thread", e);
                finish();
            }
        };

        if (xServer.screenInfo.height > xServer.screenInfo.width) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            configChangedCallback = runnable;
        } else
            runnable.run();
    }

    /** Stage 1: full screen, screen kept on, the display's highest refresh rate, the layout. */
    private void setupWindow() {
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);

        android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredRefreshRate = com.winlator.cmod.session.RefreshRate.highest(this);
        getWindow().setAttributes(params);

        setContentView(R.layout.xserver_display_activity);
    }

    /** Stage 2: loading screen, playtime, on-screen controls, installed contents. */
    private void setupScreenHelpers() {
        preloaderDialog = new PreloaderDialog(this);

        cursorLock = preferences.getBoolean("cursor_lock", true);

        playtime = new com.winlator.cmod.session.Playtime(this);
        playtime.resume();

        // On-screen controls: ui/ingame/TouchControls (YurNLator base, part 10).
        touchControls = new com.winlator.cmod.ui.ingame.TouchControls(preferences, timeoutHandler,
                () -> inputControlsView, () -> touchpadView, () -> winHandler, () -> globalCursorSpeed);

        contentsManager = new ContentsManager(this);
        contentsManager.syncContents();
    }

    /** Stage 3: the side drawer (quick menu), locked closed until opened by gesture / menu button. */
    private void setupDrawer() {
        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener(
                (view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(View drawerView) {
                drawerLayout.setScrimColor(DRAWER_SCRIM_ALPHA << 24);
                QuickMenuHost.onOpened();
                sidebar.reopen();
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                drawerLayout.setScrimColor(DRAWER_SCRIM_ALPHA << 24);
                quickMenuBridge.stopTasks();
                sidebar.hideAllPanels();
            }
        });
    }

    /** Controller discovery nodes start empty: a pad's event file exists only while it holds a slot. */
    private File resetInputDevices() {
        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            for (int i = 0; i < 4; i++) {
                File eventFile = new File(devInputDir, "event" + i);
                if (eventFile.exists())
                    eventFile.delete();
            }
        }
        return devInputDir;
    }

    /** Stage 4: Windows-side input (WinHandler) and the gyroscope. */
    private void setupInput(File devInputDir) {
        winHandler = new WinHandler(this);
        gyroInput = new GyroInput(this, new GyroInput.Output() {
            @Override public void moveMouse(int dx, int dy) {
                if (xServer == null) return;
                // In a game the camera reads Windows input (raw input / DirectInput, or the cursor
                // Wine moves itself); a moved X pointer is ignored once the game has grabbed it.
                // So: Windows input (like Relative mouse) while the game holds the mouse.
                int mode = gyroInput != null ? gyroInput.mouseMode : GyroInput.MOUSE_AUTO;
                boolean game = mode == GyroInput.MOUSE_GAME || (mode == GyroInput.MOUSE_AUTO
                        && (xServer.isRelativeMouseMovement() || xServer.grabManager.getWindow() != null));
                if (game && winHandler != null) winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                else xServer.injectPointerMoveDelta(dx, dy);
            }
            @Override public void stickChanged() { if (winHandler != null) winHandler.resendForGyro(); }
            @Override public boolean isButtonPressed(int index) {
                if (index >= GyroInput.BUTTON_KEY_BASE)
                    return xServer != null && xServer.keyboard.isKeyPressed((byte) (index - GyroInput.BUTTON_KEY_BASE));
                if (index >= GyroInput.BUTTON_MOUSE_BASE) {
                    if (xServer == null) return false;
                    Pointer.Button b = index == GyroInput.BUTTON_MOUSE_BASE ? Pointer.Button.BUTTON_LEFT
                            : index == GyroInput.BUTTON_MOUSE_BASE + 1 ? Pointer.Button.BUTTON_RIGHT : Pointer.Button.BUTTON_MIDDLE;
                    return xServer.pointer.isButtonPressed(b);
                }
                return winHandler != null && winHandler.isGamepadButtonPressed(index);
            }
        });
        winHandler.setGyro(gyroInput);
        winHandler.setFakeInputPath(devInputDir.getAbsolutePath());
    }

    /** Stage 5: the container and the game's shortcut from the intent (false: no container, closing). */
    private boolean resolveContainerAndShortcut() {
        containerManager = new ContainerManager(this);
        com.winlator.cmod.session.LaunchTarget target =
                com.winlator.cmod.session.LaunchTarget.resolve(getIntent(), containerManager);
        if (target == null) {
            if (getIntent().hasExtra("shortcut_path")
                    && !com.winlator.cmod.session.LaunchTarget.isValidShortcutPath(
                            getIntent().getStringExtra("shortcut_path"))) {
                Toast.makeText(this, UiStrings.get(R.string.shortcut_not_available), Toast.LENGTH_LONG).show();
            }
            finish();
            return false;
        }
        container = target.container;
        shortcut = target.shortcut;
        playtime.setShortcut(shortcut);
        if (!containerManager.activateContainer(container)) {
            Toast.makeText(this, UiStrings.get(R.string.l_cs_container_activation_failed), Toast.LENGTH_LONG).show();
            finish();
            return false;
        }
        containerActivated = true;
        playtime.countLaunch();

        // Bundle finder run: end the session by itself when YurNBench is done, crashed or hung.
        if (getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false)) {
            int measure = getIntent().getIntExtra(com.winlator.cmod.bench.Bench.EXTRA_GAME_MEASURE, 0);
            // A game: its frames measured by our HUD (session/HudController shows it: hudMode in the run's shortcut).
            // -1: until the game ends.
            if (measure != 0) com.winlator.cmod.bench.GameWatchdog.start(this, hud::modern,
                    getIntent().getIntExtra(com.winlator.cmod.bench.Bench.EXTRA_GAME_WARMUP, 15), measure,
                    () -> runOnUiThread(this::exit));
        }
        return true;
    }

    /** Stage 6: the Wine / Proton build and whether this launch runs on Wayland. */
    private boolean resolveWine(com.winlator.cmod.session.LaunchConfig lc) {
        String wmClass = lc.getWmClass();
        Log.d("XServerDisplayActivity", "Startup wmClass: " + wmClass);

        firstTimeBoot = container.getExtra("imgVersion").isEmpty();

        boolean useShortcut = shortcut != null && !getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false);
        wineVersion = useShortcut ? shortcut.getWineVersion() : container.getWineVersion();
        wineInfo = useShortcut ? WineInfo.installedRuntime(this, contentsManager, wineVersion)
                : WineInfo.fromIdentifier(this, contentsManager, wineVersion);
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) {
            Toast.makeText(this, UiStrings.get(R.string.l_ed_selected_wine_proton_is_not_installed), Toast.LENGTH_LONG).show();
            finish();
            return false;
        }

        imageFs.setWinePath(wineInfo.path);

        // Wayland display backend (experimental): needs a layer with winewayland.so.
        waylandMode = launchConfig.getWayland() && com.winlator.cmod.session.WaylandSupport.isLayerCapable(wineInfo.path);
        if (launchConfig.getWayland() && !waylandMode) {
            Log.w("XServerDisplayActivity", "wayland: layer " + wineInfo.path + " has no winewayland.so, launching on X11");
            runOnUiThread(() -> Toast.makeText(this, UiStrings.get(R.string.l_xs_this_proton_has_no_wayland_driver), Toast.LENGTH_LONG).show());
        }
        return true;
    }

    /** Stage 7: what the session log and the HUD learn from Wine's output (session/SessionLog). */
    private void setupLogCallbacks(boolean enableLogs, com.winlator.cmod.session.LaunchConfig lc) {
        debugDialog = com.winlator.cmod.session.SessionLog.install(this, enableLogs, shortcut, lc.getDxwrapperConfig(),
                () -> graphicsDriverConfig != null ? graphicsDriverConfig.get("version") : null,
                new com.winlator.cmod.session.SessionLog.Host() {
                    @Override public void gpuEvent(String detail) { gpuWatchdog.event(detail); }
                    @Override public void gpuDeviceError(String detail) { reportGpuDeviceError(detail); }
                    @Override public void dxvkBuild(String build) { dxvkBuild = build; }
                    @Override public void api(String label) {
                        actualApi = label;
                        WinlatorHUD m = hud.modern();
                        if (m != null) m.setApiLabel(label);
                        if (isSyntheticBenchmark()) runOnUiThread(() -> { if (benchOverlay != null) benchOverlay.graphics(label, null); });
                    }
                    @Override public void driver(String label) {
                        actualDriver = label;
                        WinlatorHUD m = hud.modern();
                        if (m != null) m.setDriverLabel(label);
                        if (isSyntheticBenchmark()) runOnUiThread(() -> { if (benchOverlay != null) benchOverlay.graphics(null, label); });
                    }
                });
    }

    private void reportGpuDeviceError(String detail) {
        reportGpuDeviceError(detail, false);
    }

    private void reportGpuDeviceError(String detail, boolean timeout) {
        if (gpuMonitoringEnded || !gpuDeviceError.compareAndSet(false, true)) return;
        if (shaderSession != null) shaderSession.gpuFailure();
        Thread benchmarkTimer = benchWatchdog;
        if (benchmarkTimer != null) benchmarkTimer.interrupt();
        // Cleanup may block in nativeDestroy before the normal Wine shutdown is reached.
        // Only stop the guest belonging to this launch, never the Android process.
        GuestProgramLauncherComponent launcher = guestProgramLauncherComponent;
        int guest = GuestProgramLauncherComponent.getPid();
        if (launcher != null && guest > 0) new Thread(() -> {
            try { Thread.sleep(2000); }
            catch (InterruptedException stopped) { return; }
            if (!gpuMonitoringEnded) launcher.stopIfCurrent(guest);
        }, "GpuEmergencyStop").start();
        new Thread(() -> {
            gpuWatchdog.save(getFilesDir(), detail);
            final com.winlator.cmod.bench.Bench bench = com.winlator.cmod.bench.Bench.INSTANCE;
            final boolean benchmark = getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false);
            final String message = detail.substring(0, Math.min(detail.length(), 400));
            try {
                String wrapper = graphicsDriverConfig == null ? "" : graphicsDriverConfig.getOrDefault("wrapper", "");
                boolean recorded = benchmark
                        ? bench.stopForGpuDeviceError(this, container, message, wrapper)
                        : bench.recordCubeGpuError(this, getIntent(), container, wrapper, message);
                if (!recorded) {
                    String source = getIntent().getStringExtra("shortcut_name");
                    if (source == null || source.isEmpty()) source = shortcut != null ? shortcut.name : container.getName();
                    String driver = actualDriver != null ? actualDriver : graphicsDriverConfig == null ? "" : graphicsDriverConfig.get("version");
                    String api = actualApi != null ? actualApi : message;
                    boolean dx12 = api.contains("DX12") || api.contains("D3D12");
                    boolean dx11 = api.contains("DX11") || api.contains("D3D11");
                    KeyValueSet layers = DXVKConfigDialog.parseConfig(launchConfig.getDxwrapperConfig());
                    bench.recordGpuDeviceError(this, wineVersion, driver == null ? "" : driver,
                            wrapper,
                            dx11 ? layers.get("version") : "",
                            dx12 ? layers.get("vkd3dVersion") : "", source, message);
                }
            } catch (Exception e) {
                Log.e("XServerDisplayActivity", "Could not save GPU device error", e);
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                int notice = timeout ? R.string.l_gpu_call_timeout
                        : benchmark ? R.string.l_gpu_device_error_bench : R.string.l_gpu_device_error_notice;
                Toast.makeText(this, UiStrings.get(notice), Toast.LENGTH_LONG).show();
                lifecycle.exit();
            });
        }, "GpuFailure").start();
    }

    /** Stage 8: the launch's drivers, emulator, wrapper and input options into the screen's fields. */
    private void applyLaunchConfig(com.winlator.cmod.session.LaunchConfig lc) {
        graphicsDriver = lc.getGraphicsDriver();
        String graphicsDriverConfig = lc.getGraphicsDriverConfig();
        audioDriver = lc.getAudioDriver();
        midiSoundFont = container.getMIDISoundFont();
        dxwrapper = lc.getDxwrapper();
        String dxwrapperConfig = lc.getDxwrapperConfig();
        winHandler.setInputType((byte) lc.getInputType());
        if (inputControlsView != null) inputControlsView.setPcInput(com.winlator.cmod.session.GamepadApi.PC.equals(lc.getPadApi()));
        lc_all = lc.getLcAll();

        Intent intent = getIntent();
        Log.d("XServerDisplayActivity", "Intent Extras: " + intent.getExtras());

        if (shortcut != null) {
            boolean xinputDisabledFromShortcut = lc.getXinputDisabled();
            winHandler.setXInputDisabled(xinputDisabledFromShortcut);
            if (!lc.getVkbasaltConfig().isEmpty()) vkbasaltConfig = lc.getVkbasaltConfig();
            Log.d("XServerDisplayActivity", "XInput Disabled from Shortcut: " + xinputDisabledFromShortcut);
            simulateTouchScreen = lc.getSimulateTouchScreen();
            isRelativeMouseMovement = lc.getRelativeMouse();
            isMouseDisabled = lc.getMouseDisabled();
        }

        this.graphicsDriverConfig = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(graphicsDriverConfig);
        // A bundled Turnip no longer in the APK -> the current one; a newly bundled one is unpacked now
        // (the renderer, Wayland and the game all read the driver from here).
        String driverId = this.graphicsDriverConfig.get("version");
        boolean autoMali = com.winlator.cmod.contents.AutoMaliDriver.ID.equals(driverId);
        if (!autoMali && driverId != null && !driverId.isEmpty() && !"System".equalsIgnoreCase(driverId)) {
            com.winlator.cmod.contents.AdrenotoolsManager atm = new com.winlator.cmod.contents.AdrenotoolsManager(this);
            String resolved = atm.resolveBundled(driverId);
            if (atm.isFromResources(resolved)) atm.extractDriverFromResources(resolved);
            this.graphicsDriverConfig.put("version", resolved);
        }
        surfaceFormat = isSyntheticBenchmark() ? (waylandMode ? "rgba8" : "bgra8")
                : RendererSetup.surfaceFormat(this, container, shortcut,
                        autoMali ? "System" : this.graphicsDriverConfig.get("version"), waylandMode);
        this.dxwrapperConfig = DXVKConfigDialog.parseConfig(dxwrapperConfig);

        if (!wineInfo.isWin64()) {
            onExtractFileListener = (file, size) -> {
                String path = file.getPath();
                if (path.contains("system32/"))
                    return null;
                return new File(path.replace("syswow64/", "system32/"));
            };
        }
    }

    /** Stage 9: the X server and what its windows tell the screen (first picture, HUD, cores). */
    private void createXServer(String screenSize) {
        int format = RendererSetup.xServerFormat(container, shortcut, surfaceFormat);
        ScreenInfo info = new ScreenInfo(screenSize);
        xServer = "xplus".equals(launchConfig.getDisplayBackend())
                ? new com.winlator.cmod.widget.NativeX11InputProxy(info, format)
                : new XServer(info, format);
        xServer.setWinHandler(winHandler);
        xServer.setRelativeMouseMovement(isRelativeMouseMovement);
        com.winlator.cmod.session.RefreshRate.advertise(this, xServer, wineInfo);
        // The HUD's resolution: the game's (the mode it set inside the container's screen).
        final XServer xs = xServer;
        com.winlator.cmod.widget.banner.HudSession.gameResolution =
                () -> xs.displayMode.getWidth() + "x" + xs.displayMode.getHeight();

        boolean[] winStarted = { false };

        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            @Override
            public void onUpdateWindowContent(Window window) {
                if (!winStarted[0] && window.isApplicationWindow()) {
                    if (!simulateTouchScreen) {
                        xServerView.setCursorVisible(true);
                    }
                    preloaderDialog.closeOnUiThread();
                    desktopStartup.displayed();
                    android.util.Log.i("XServerDisplayActivity", "First application window content");
                    winStarted[0] = true;
                }

                hudTracker.onWindowContent(window);
            }

            @Override
            public void onMapWindow(Window window) {
                cpuAffinity.apply(window, winHandler);
            }

            @Override
            public void onModifyWindowProperty(Window window, Property property) {
                hudTracker.onWindowProperty(window, property);
            }

            @Override
            public void onDestroyWindow(Window window) {
                hudTracker.onWindowProperty(window, null);
            }
        });
    }

    private void handleCapturedPointer(MotionEvent event) {
        com.winlator.cmod.session.CapturedMouse.handle(event, xServer, winHandler, xform);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sessionLease == null) return;
        lifecycle.resume();
        gpuWatchdog.resume(true);
    }

    @Override
    public void onPause() {
        if (sessionLease == null) { super.onPause(); return; }
        gpuWatchdog.resume(false);
        if (inputControlsView != null) inputControlsView.cancelLayoutTouches();
        if (layoutSwitcher != null) layoutSwitcher.dismiss();
        lifecycle.beforePause();
        super.onPause();
        lifecycle.afterPause();
    }

    void enterPipMode() { lifecycle.enterPip(); }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
            Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        lifecycle.pipChanged(isInPictureInPictureMode);
    }

    void exit() {
        if (gpuMonitoringEnded || gpuDeviceError.get()) return; // GpuFailure will exit after persisting the result.
        String error = gpuWatchdog.deviceError();
        if (error != null) {
            reportGpuDeviceError(error);
            return;
        }
        gpuMonitoringEnded = true;
        gpuWatchdog.close();
        sessionLease.markClosing();
        lifecycle.exit();
    }

    @Override
    protected void onDestroy() {
        if (sessionLease == null) { super.onDestroy(); return; }
        sessionLease.markClosing();
        com.winlator.cmod.session.WineSessionService.stop(this);
        if (shaderSession != null) shaderSession.detachUi();
        gpuMonitoringEnded = true;
        gpuWatchdog.close();
        if (xServerView != null && xServerView.frameDiagnostics != null) xServerView.frameDiagnostics.close();
        if (waylandMode) com.winlator.cmod.wayland.WaylandCompositor.setDeviceLostListener(null);
        if (benchWatchdog != null) {
            benchWatchdog.interrupt();
            benchWatchdog = null;
        }
        synchronized (preparationLifecycleLock) {
            if (preparationThread != null) preparationThread.interrupt();
        }
        com.winlator.cmod.store.steam.AchievementWatcher.stop();
        com.winlator.cmod.store.epic.EpicAchievements.stop();
        com.winlator.cmod.store.steam.SteamPlaying.stop();
        if (gameExitWatcher != null) gameExitWatcher.stop();
        if (xplusLogcat != null) xplusLogcat.destroy();
        lifecycle.destroy();
        if (panvkLogcat != null) {
            panvkLogcat.destroy();
            panvkLogcat = null;
        }
        if (systemLogcat != null) {
            systemLogcat.destroy();
            systemLogcat = null;
        }
        if (debugDialog != null) {
            ProcessHelper.removeDebugCallback(debugDialog);
            debugDialog.closeLog();
        }
        synchronized (preparationLifecycleLock) {
            if (preparationInProgress) deactivateAfterPreparation = true;
            else deactivateContainerSession();
        }
        super.onDestroy();
    }

    private void finishContainerPreparation() {
        synchronized (preparationLifecycleLock) {
            preparationInProgress = false;
            preparationThread = null;
            if (deactivateAfterPreparation) {
                deactivateAfterPreparation = false;
                deactivateContainerSession();
            }
        }
    }

    private void deactivateContainerSession() {
        if (containerActivated && containerManager != null && container != null) {
            containerManager.deactivateContainer(container.id);
            containerActivated = false;
        }
        lifecycle.releaseWhenStopped(sessionLease);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (playtime != null) playtime.pause();
    }

    @Override
    public void onBackPressed() { lifecycle.back(); }

    void showVibrationDialog() { com.winlator.cmod.ui.ingame.InputDispatch.showVibrationDialog(this, winHandler); }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        lifecycle.focusChanged(hasFocus);
    }

    /** The compositor's frame-generation rates for the HUD, only while frame generation is on
     *  (its presented rate counts every screen update, so with it off the HUD showed a pair). */
    private float[] waylandFrameGenStats() {
        if (!frameGen().on()) return null;
        try { return com.winlator.cmod.wayland.WaylandCompositor.nativeFrameGenStats(); }
        catch (Throwable t) { return null; }
    }

    private void checkPreparationInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || gpuDeviceError.get())
            throw new InterruptedException("Container preparation interrupted");
    }

    /** Reload persisted setup markers after waiting for another session to finish preparing this container. */
    private boolean reloadContainerStateForPreparation() {
        try {
            String json = FileUtils.readString(container.getConfigFile());
            if (json == null || json.trim().isEmpty()) return false;
            container.loadData(new org.json.JSONObject(json));
            return true;
        } catch (Exception e) {
            android.util.Log.e("XServerDisplayActivity", "Could not reload container state before preparation", e);
            return false;
        }
    }

    /** Gets the prefix ready for this launch: session/PrefixSetup (YurNLator base, part 5). */
    private boolean setupWineSystemFiles() {
        String wrapperId = DxWrapperFiles.wrapperId(this.dxwrapper, dxwrapperConfig.get("version"),
                dxwrapperConfig.get("vkd3dVersion"), dxwrapperConfig.get("ddrawrapper"));
        // The same removable volume can receive a different Android mount alias after reconnect.
        // Refresh all container drives even when opening the container without a game shortcut.
        try { com.winlator.cmod.core.ExternalDrives.refreshMappings(container); }
        catch (Throwable t) { android.util.Log.w("ExternalDrives", "refresh mappings", t); }
        // A game on a memory card whose container has no drive for that card yet (added before,
        // or moved to another container): give the card a drive before Wine looks for the game.
        if (shortcut != null) {
            try { com.winlator.cmod.core.ExternalDrives.ensureMappedFor(container, shortcut.path); }
            catch (Throwable t) { android.util.Log.w("ExternalDrives", "launch", t); }
        }
        return new com.winlator.cmod.session.PrefixSetup(this, imageFs, wineInfo, container, launchConfig, xServer.screenInfo,
                waylandMode, onExtractFileListener, dxWrapperFiles()).run(wrapperId, envVars);
    }

    private void setupXEnvironment() throws PackageManager.NameNotFoundException {

        // Environment and command of the launch: session/LaunchEnv (YurNLator base, part 6).
        com.winlator.cmod.session.LaunchEnv.base(envVars, sessionLogs, lc_all, imageFs.wineprefix);

        FileUtils.clear(imageFs.getTmpDir());

        String componentCommand = ComponentExecInstaller.command(container, getIntent());
        if (componentCommand == null && shortcut != null
                && !com.winlator.cmod.session.LaunchEnv.hasValidExecutablePath(shortcut)) {
            Toast.makeText(this, UiStrings.get(R.string.shortcut_executable_missing), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // The game's process and what the launch adds to its environment: session/GuestLaunch.
        java.util.function.Consumer<String> log = line -> { if (debugDialog != null) debugDialog.call(line); };
        guestProgramLauncherComponent = com.winlator.cmod.session.GuestLaunch.create(this, contentsManager, container,
                shortcut, wineVersion, wineInfo, launchConfig, xServer.screenInfo, getOverrideEnvVars(), waylandMode, componentCommand, log, () -> {
                    if (waylandMode || !(xServerView instanceof com.winlator.cmod.widget.VulkanXServerView)
                            || !com.winlator.cmod.core.OpenGLDriverDefaults.isTurnipDriver(graphicsDriverConfig.get("version"))
                            || !com.winlator.cmod.core.GPUInformation.isAdrenoGPU(this)) return;
                    // RDR2 on Turnip can present a solid red RGBA AHB. Vulkan already decodes
                    // the BGRA view, so only the user's explicit channel swap should remain.
                    surfaceFormat = "bgra8";
                    ((com.winlator.cmod.widget.VulkanXServerView) xServerView).setSwapRB(
                            shortcut != null ? shortcut.getRendererSwapRB() : container.getRendererSwapRB(), false);
                    log.accept("[YurNLator] RDR2: Turnip BGRA direct frames, automatic R/B swap disabled");
                });
        if (shortcut == null && componentCommand == null &&
                !getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_BENCH, false)) {
            guestProgramLauncherComponent.setDesktopStartup(desktopStartup,
                    () -> !gpuMonitoringEnded && !gpuDeviceError.get() && !isFinishing() && !isDestroyed(), log);
        }
        guestProgramLauncherComponent.setSurfaceFormat(surfaceFormat);
        com.winlator.cmod.session.GuestLaunch.environment(this, container, shortcut, envVars, graphicsDriver,
                cpuAffinity.wineCpuTopology(), log);
        // Precise sensors (root / ADB, Settings): CPU / GPU load, clocks and temperatures for both HUDs.
        com.winlator.cmod.core.HudSensorFeed.INSTANCE.start(this, imageFs.getRootDir());
        // MangoHud as the HUD: loaded with the game (it can't be added to a running one).
        if (!isSyntheticBenchmark()) hud.prepareLaunch(envVars, log);

        if (overrideEnvVars != null) {
            envVars.putAll(overrideEnvVars);
            overrideEnvVars.clear();
        }
        if (isSyntheticBenchmark()) {
            log.accept("[YurNBench] driver=" + graphicsDriverConfig.get("version")
                    + " wrapper=" + graphicsDriverConfig.get("wrapper")
                    + " dxvk=" + dxwrapperConfig.get("version")
                    + " vkd3d=" + dxwrapperConfig.get("vkd3dVersion"));
            envVars.remove("DXVK_HUD");
            envVars.remove("GALLIUM_HUD");
            envVars.put("MANGOHUD", "0");
        }

        // SysV shm, X server and audio servers: session/XEnvironmentSetup.
        environment = com.winlator.cmod.session.XEnvironmentSetup.create(this, imageFs, xServer, audioDriver, envVars);

        if (debugDialog != null) log.accept("[YurNLator] package=" + getPackageName());
        if (sessionLogs.xplus() && debugDialog != null) {
            if (!waylandMode && xServerView instanceof NativeX11View) {
                NativeX11View view = (NativeX11View) xServerView;
                xplusLogcat = com.winlator.cmod.session.SystemSessionLog.startXplus(log);
                log.accept("[X++] mono_ns=" + System.nanoTime() + " pid=" + android.os.Process.myPid()
                        + " apk=" + BuildConfig.VERSION_NAME
                        + " mode=" + (shortcut != null ? shortcut.getRendererPresentMode() : container.getRendererPresentMode())
                        + " renderer=" + view.getBackendName() + " driver=" + view.resolvedRendererDriver
                        + " format=" + surfaceFormat + " colors=" + sessionLogs.frameColors()
                        + " capture=" + (xplusLogcat != null));
                if (xplusLogcat != null) view.setDiagnosticsEnabled(true);
            } else {
                log.accept("[X++] skipped, display=" + (waylandMode ? "Wayland" : launchConfig.getDisplayBackend()));
            }
        }
        if (sessionLogs.panvkMemory() && debugDialog != null) {
            File events = com.winlator.cmod.session.PanvkMemory.configure(envVars, debugDialog.getSessionFile());
            if (events != null) {
                if (panvkLogcat != null) panvkLogcat.destroy();
                panvkLogcat = com.winlator.cmod.session.SystemSessionLog.startPanvk(events);
                log.accept("[YurNLator] PanVK memory: enabled interval_ms=" + envVars.get("PANVK_MEM_LOG_MS")
                        + " events=" + (panvkLogcat != null) + " driver=" + graphicsDriverConfig.get("version")
                        + " wrapper=" + graphicsDriverConfig.get("wrapper"));
            } else {
                log.accept("[YurNLator] PanVK memory: file unavailable");
            }
        }
        if (componentCommand == null && !isSyntheticBenchmark() && shortcut != null) {
            String driver = graphicsDriverConfig.getOrDefault("version", "System");
            String identity = new java.util.TreeMap<>(graphicsDriverConfig) + "|" + dxwrapper + "|"
                    + dxwrapperConfig + "|" + wineVersion + "|" + waylandMode;
            shaderSession = com.winlator.cmod.session.ShaderSession.create(this, container, shortcut,
                    driver, identity, debugDialog != null ? debugDialog.getSessionFile() : null);
            if (shaderSession != null) {
                if (shaderSession.diagnosticsEnabled() && panvkLogcat == null && debugDialog != null) {
                    File sessionFile = debugDialog.getSessionFile();
                    if (sessionFile != null) {
                        File gpuLog = new File(sessionFile.getAbsolutePath().replaceFirst("[.]txt$", ".panvk-system.log"));
                        panvkLogcat = com.winlator.cmod.session.SystemSessionLog.startPanvk(gpuLog);
                    }
                }
                shaderSession.setProgress(preloaderDialog::shaderProgress);
                guestProgramLauncherComponent.setShaderSession(shaderSession);
                log.accept("[YurNLator] Shader capture requested, driver=" + driver);
            }
        }
        if (xServerView != null && xServerView.frameDiagnostics != null) {
            xServerView.frameDiagnostics.configuration(envVars, surfaceFormat,
                    shortcut != null ? shortcut.getRendererSwapRB() : container.getRendererSwapRB(),
                    shortcut != null ? shortcut.getRendererPresentMode() : container.getRendererPresentMode());
        }
        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback(status -> {
            String result = "[YurNLator] Wine exit code=" + status;
            Log.i("GuestLauncher", result);
            if (!gpuMonitoringEnded) log.accept(result);
            runOnUiThread(() -> {
                if (!gpuMonitoringEnded && !gpuDeviceError.get() && desktopStartup.failedBeforeDisplay()) {
                    Toast.makeText(this, UiStrings.get(R.string.wine_desktop_closed, status), Toast.LENGTH_LONG).show();
                }
                exit();
            });
        });

        environment.addComponent(guestProgramLauncherComponent);

        new File(imageFs.getRootDir(), "dev/input").mkdirs();

        if (componentCommand == null && !isSyntheticBenchmark()) {
            guestProgramLauncherComponent.setPreload(() -> com.winlator.cmod.session.ResourcePreload.run(
                    this, container, shortcut, wineInfo.path, imageFs.getRootDir(), log));
        }
        environment.startEnvironmentComponents();
        if (Thread.currentThread().isInterrupted() || gpuMonitoringEnded) return;
        if (perf != null) perf.start();

        // The game closed (task manager, its own exit): end the session instead of leaving Wine's
        // desktop running. Not for a YurNBench run: its watchdog reads the results and ends it.
        if (shortcut != null && !isSyntheticBenchmark()) {
            gameExitWatcher = new com.winlator.cmod.session.GameExitWatcher(
                    com.winlator.cmod.session.GameExitWatcher.exeOf(shortcut.path), () -> { runOnUiThread(this::exit); return kotlin.Unit.INSTANCE; });
            gameExitWatcher.start();
        }

        winHandler.start();

        if (componentCommand != null) {
            preloaderDialog.closeOnUiThread();
            View sessionView = findViewById(R.id.FLXServerDisplay);
            sessionView.post(new Runnable() {
                @Override public void run() {
                    if (isFinishing() || isDestroyed()) return;
                    if (ComponentExecInstaller.hasResult(container, getIntent())) exit();
                    else sessionView.postDelayed(this, 500);
                }
            });
        }

        if (wineRequestHandler != null)
            wineRequestHandler.start();

        dxwrapperConfig = null;

    }

    public void assignNativeTaskAffinity(int pid, String className, boolean wow64) {
        cpuAffinity.apply(pid, className, wow64, winHandler);
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);

        // The view that shows the X server's picture (session/RendererSetup).
        xServerView = RendererSetup.create(this, xServer, container, shortcut, graphicsDriverConfig.get("version"), surfaceFormat);
        final XServerRendererView renderer = xServerView;
        if (sessionLogs.frameColors() && debugDialog != null && !waylandMode) {
            renderer.frameDiagnostics = new com.winlator.cmod.session.FrameDiagnostics(renderer, debugDialog::call);
        }

        if (waylandMode) {
            gpuWatchdog.start("Wayland", com.winlator.cmod.wayland.WaylandCompositor::gpuCallStatus,
                    this::reportGpuDeviceError);
        } else if (renderer instanceof NativeX11View && ((NativeX11View) renderer).isVulkanBackend()) {
            gpuWatchdog.start("Native X11", NativeX11View::gpuCallStatus, this::reportGpuDeviceError);
        } else if (renderer instanceof com.winlator.cmod.widget.VulkanXServerView) {
            gpuWatchdog.start("X11", com.winlator.cmod.widget.VulkanXServerView::gpuCallStatus,
                    this::reportGpuDeviceError);
        }
        rootView.addView(xServerView);
        if (renderer instanceof NativeX11View) {
            ((NativeX11View) renderer).setReadyCallback(() -> {
                android.util.Log.i("XServerDisplayActivity", "Native X11 ready");
                desktopStartup.displayed();
                if (!simulateTouchScreen) renderer.setCursorVisible(true);
                preloaderDialog.closeOnUiThread();
            });
        }
        if (waylandMode) {
            com.winlator.cmod.wayland.WaylandCompositor.setDeviceLostListener(
                    () -> reportGpuDeviceError("Wayland Vulkan: VK_ERROR_DEVICE_LOST"));
            // The embedded Wayland compositor: session/WaylandLaunch.
            waylandSession = com.winlator.cmod.session.WaylandLaunch.start(this, xServer, rootView, xServerView,
                    graphicsDriverConfig != null ? graphicsDriverConfig.get("version") : null, container, shortcut,
                    launchConfig != null && launchConfig.getFullscreenStretched(), preloaderDialog, hud, desktopStartup);
            com.winlator.cmod.session.LoadingScreen.closeWhenGameRuns(this, shortcut, preloaderDialog);
        }

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        com.winlator.cmod.ui.ingame.TouchControls.Views touchViews = touchControls.createViews(this, rootView, xServer,
                globalCursorSpeed, isMouseDisabled,
                () -> { if (!drawerLayout.isDrawerOpen(GravityCompat.START)) drawerLayout.openDrawer(GravityCompat.START); },
                cursorLock ? (view, event) -> { handleCapturedPointer(event); return true; } : null);
        touchpadView = touchViews.touchpad;
        inputControlsView = touchViews.controls;
        layoutSwitcher = new com.winlator.cmod.ui.ingame.LayoutSwitcher(rootView, inputControlsView, inputControlsManager, touchControls);
        inputControlsView.setLayoutVisibilityListener(layoutSwitcher::syncVisibility);
        inputControlsView.configureLayouts(inputControlsManager, globalCursorSpeed, () -> {
            if (winHandler != null) winHandler.sendGamepadState();
        });
        if (launchConfig != null) inputControlsView.setPcInput(com.winlator.cmod.session.GamepadApi.PC.equals(launchConfig.getPadApi()));
        inputControlsView.setPcMouseSpeed(com.winlator.cmod.inputcontrols.PcInput.speed(container, shortcut));

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        if (isTimeoutEnabled) {
            startTouchscreenTimeout();
        }

        // The HUD the game (else the container) saved: ours, Bannerlator's styles next to it, or
        // MangoHud (in the game itself: nothing here).
        if (isSyntheticBenchmark()) {
            String stack = getIntent().getStringExtra(com.winlator.cmod.bench.Bench.EXTRA_STACK_LABEL);
            benchOverlay = new com.winlator.cmod.bench.BenchOverlay(this, wineVersion, stack == null ? "" : stack,
                    com.winlator.cmod.core.GPUInformation.getRenderer(null, null));
            if (getIntent().getBooleanExtra(com.winlator.cmod.bench.Bench.EXTRA_VULKAN, false)) {
                benchOverlay.vulkan(() -> {
                    com.winlator.cmod.bench.Bench.INSTANCE.cancelVulkan(this, container);
                    exit();
                });
            }
            rootView.addView(benchOverlay, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            updateBenchmarkBounds();
            benchWatchdog = com.winlator.cmod.bench.Watchdog.start(this, container, (status, live) -> {
                float battery = com.winlator.cmod.bench.Bench.INSTANCE.temperature(this);
                runOnUiThread(() -> {
                    if (isDestroyed() || benchOverlay == null) return;
                    updateBenchmarkBounds();
                    benchOverlay.update(status, live, battery);
                });
            }, line -> {
                if (debugDialog == null) return;
                try {
                    debugDialog.call(line);
                } catch (RuntimeException e) {
                    android.util.Log.w("YurNBench", "Could not write benchmark diagnostics", e);
                }
            }, () -> runOnUiThread(this::exit));
        } else {
            hud.createAtLaunch();
        }

        if (launchConfig != null && launchConfig.getFullscreenStretched()) scaling.toggleFullscreen();

        if (shortcut != null && launchConfig != null) {
            touchpadView.setSimTouchScreen(launchConfig.getSimulateTouchScreen());
        }

        AppUtils.observeSoftKeyboardVisibility(drawerLayout, renderer::setScreenOffsetYRelativeToCursor);

        sidebar.setupHud();
        sidebar.setupGraphics();
        quickMenuBridge.applySaved();
        applyFrameGen();
        // Every renderer: direct (DRI3) frames tell the HUD which window is the game's.
        xServerView.setDirectFrameListener(hudTracker::onDirectFrame);
    }

    ActivityResultLauncher<Intent> controlsEditorActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (editInputControlsCallback != null) {
                    editInputControlsCallback.run();
                    editInputControlsCallback = null;
                }
            });

    void startTouchscreenTimeout() { touchControls.startTimeout(); }

    void showInputControls(ControlsProfile profile) { touchControls.show(profile); }

    void hideInputControls() { touchControls.hide(); }

    /** Graphics settings, driver and runtime files of the launch: session/GraphicsSetup. */
    private void extractGraphicsDriverFiles() {
        if (com.winlator.cmod.contents.AutoMaliDriver.ID.equals(graphicsDriverConfig.get("version"))) {
            String resolved = com.winlator.cmod.contents.AutoMaliDriver.resolve(this);
            graphicsDriverConfig.put("version", resolved);
            if (debugDialog != null) debugDialog.call("[YurNLator] Mali automatic GPU driver: " + resolved);
        }
        com.winlator.cmod.session.GraphicsSetup.prepare(this, preferences, imageFs, envVars, container, graphicsDriver,
                graphicsDriverConfig, dxwrapper, dxwrapperConfig, vkbasaltConfig, firstTimeBoot, waylandMode,
                wineInfo.path, xServer.getSurfaceFormat() == Drawable.HAL_PIXEL_FORMAT_RGBA_8888,
                xServerView instanceof VulkanXServerView ||
                        (xServerView instanceof NativeX11View && ((NativeX11View) xServerView).isVulkanBackend()));
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // Gamepads and mice: ui/ingame/InputDispatch.
        boolean ours = com.winlator.cmod.ui.ingame.InputDispatch.motion(event, inputControlsView, winHandler, touchpadView);
        return super.dispatchGenericMotionEvent(event) || ours;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Keys: ui/ingame/InputDispatch (null = this activity's own dispatch).
        Boolean r = com.winlator.cmod.ui.ingame.InputDispatch.key(event, drawerLayout, inputControlsView, winHandler, xServer);
        return r != null ? r : super.dispatchKeyEvent(event);
    }

    /** The host FPS limit: X11 paces the game's Present idles, Wayland its buffer releases. */
    public void applyFpsLimit(int fps) {
        if (perf != null) perf.setFrameLimit(fps);
        if (xServerView != null) xServerView.setFpsLimit(fps);
        if (waylandMode) com.winlator.cmod.session.FpsLimit.applyWayland(fps);
    }

    public Shortcut getShortcut() { return shortcut; }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private DxWrapperFiles dxWrapperFiles() {
        return new DxWrapperFiles(this, imageFs, wineInfo, contentsManager, onExtractFileListener);
    }

    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    private Runnable pendingPadNotice;

    /**
     * The connected / disconnected card. While the loading screen is up (its own window, above the
     * game) the card would be hidden under it, so it waits and comes once the loading screen has
     * gone; only the newest one waits.
     */
    private void showPadNotice(String title, String subtitle) {
        Runnable show = () -> com.winlator.cmod.ui.ingame.GamepadNotice.show(findViewById(R.id.FLXServerDisplay), title, subtitle);
        boolean waiting = pendingPadNotice != null;
        pendingPadNotice = show;
        if (!waiting) flushPadNotice();
    }

    private void flushPadNotice() {
        if (pendingPadNotice == null || isFinishing()) { pendingPadNotice = null; return; }
        if (preloaderDialog != null && preloaderDialog.isShowing()) {
            timeoutHandler.postDelayed(this::flushPadNotice, 500);
            return;
        }
        Runnable show = pendingPadNotice;
        pendingPadNotice = null;
        show.run();
    }

    /** WinHandler: a physical gamepad sent its first input. The on-screen buttons step aside. */
    public void onExternalGamepadActive(String name) {
        runOnUiThread(() -> {
            boolean hid = touchControls != null && touchControls.hideForGamepad();
            String pad = name != null && !name.trim().isEmpty() ? name.trim() : getString(R.string.gamepad_notice_connected);
            String subtitle = hid ? pad + " · " + getString(R.string.gamepad_notice_osc_hidden) : pad;
            showPadNotice(getString(R.string.gamepad_notice_connected), subtitle);
        });
    }

    /** WinHandler: the last gamepad in use was unplugged; the buttons it hid come back. */
    public void onExternalGamepadGone() {
        runOnUiThread(() -> {
            boolean shown = touchControls != null && touchControls.restoreAfterGamepad();
            showPadNotice(getString(R.string.gamepad_notice_disconnected),
                    shown ? getString(R.string.gamepad_notice_osc_back) : null);
        });
    }

    public XServerRendererView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    public EnvVars getOverrideEnvVars() {
        if (overrideEnvVars == null) {
            overrideEnvVars = new EnvVars();
        }
        return overrideEnvVars;
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            com.winlator.cmod.session.WinComponentFiles.applyAudioDriver(imageFs, audioDriver);
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }

    // ---------------------------------------------------------------------------------------
    // YurNLator quick menu (ui/quickmenu): the Compose side menu reads and changes the session
    // through this bridge.
    // ---------------------------------------------------------------------------------------
    boolean quickMenuLogs = false;

    /** Frame generation setting: the game's own value first, then the container's. */
    private com.winlator.cmod.session.FrameGenSession frameGen() {
        return new com.winlator.cmod.session.FrameGenSession(shortcut, container);
    }

    String frameGenSetting(String key, String fallback) {
        return frameGen().setting(key, fallback);
    }

    /** Frame generation runs in the host Vulkan renderer (win-fg or LSFG), switched live. */
    void applyFrameGen() {
        if (waylandMode) {
            com.winlator.cmod.session.FrameGenSession fg = frameGen();
            fg.applyWayland(this);
            if (fg.on()) com.winlator.cmod.session.FrameGenSession.reportWaylandProblem(this,
                    line -> { if (debugDialog != null) debugDialog.call(line); });
            return;
        }
        if (xServerView instanceof VulkanXServerView) frameGen().apply(this, (VulkanXServerView) xServerView);
        else if (xServerView instanceof NativeX11View) {
            NativeX11View view = (NativeX11View) xServerView;
            com.winlator.cmod.session.FrameGenSession fg = frameGen();
            String engine = fg.engine(this);
            boolean lsfg = com.winlator.cmod.core.WinFrameGen.ENGINE_LSFG.equals(engine);
            File cache = com.winlator.cmod.core.LsfgNative.cacheFile(this);
            view.setFrameGenerationEngine(engine);
            view.setFrameGenerationPreset(fg.preset());
            int flow = Math.round(fg.flowScale() * 100f);
            if (com.winlator.cmod.core.WinFrameGen.ENGINE_WFG.equals(engine)) {
                // Native WFG selects the flow resolution by quality band.
                flow = fg.preset() == 0 ? 90 : fg.preset() == 1 ? 70 : 60;
            }
            view.setFrameGenerationConfig(fg.on(), lsfg && cache.isFile() ? cache.getAbsolutePath() : null,
                    fg.multiplier(), com.winlator.cmod.core.WinFrameGen.ENGINE_WINFG.equals(engine) ? 0 : fg.target(),
                    flow,
                    getWindowManager().getDefaultDisplay().getRefreshRate());
        }
    }

    String frameGenEngine() {
        return frameGen().engine(this);
    }

    GyroInput gyroInput;
    final XServerQuickMenuBridge quickMenuBridge = new XServerQuickMenuBridge(this);
    /** Pause / resume, picture-in-picture, back, focus, exit (GameLifecycle). */
    final GameLifecycle lifecycle = new GameLifecycle(this);
    final XServerSidebar sidebar = new XServerSidebar(this);

}
