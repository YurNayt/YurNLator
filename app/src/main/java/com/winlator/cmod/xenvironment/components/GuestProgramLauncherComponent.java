package com.winlator.cmod.xenvironment.components;

import android.app.Service;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.os.Process;
import android.util.Log;
import com.winlator.cmod.session.DesktopStartup;
import com.winlator.cmod.session.WineShutdown;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import com.winlator.cmod.session.WinePrefixUpdate;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.box64.Box64Preset;
import com.winlator.cmod.box64.Box64PresetManager;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.AvxMode;
import com.winlator.cmod.core.Cross86Runtime;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.fexcore.FEXCoreManager;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.fexcore.FEXCorePresetManager;
import com.winlator.cmod.fexcore.FexDiskCache;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.EnvironmentComponent;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;

public class GuestProgramLauncherComponent extends EnvironmentComponent {
    public static final String GTA_CLOCK_OFFSET_ENV = "YURN_GTA_TIME_OFFSET_SECONDS";
    public static final String GTA_CLOCK_START_ENV = "YURN_GTA_TIME_START_EPOCH";
    private String guestExecutable;
    private DesktopStartup desktopStartup;
    private BooleanSupplier sessionActive;
    private Consumer<String> sessionLog;

    public void setDesktopStartup(DesktopStartup startup, BooleanSupplier active, Consumer<String> log) {
        desktopStartup = startup;
        sessionActive = active;
        sessionLog = log;
    }

    private static volatile int pid = -1;
    private static GuestProgramLauncherComponent activeLauncher;

    /** The guest launcher process (performance controls raise its subtree's priority); -1 when none. */
    public static int getPid() { return pid; }
    private String[] bindingPaths;
    private EnvVars envVars;
    private WineInfo wineInfo;
    private String surfaceFormat = "rgba8";
    private String box64Preset = Box64Preset.COMPATIBILITY;
    private String fexcorePreset = FEXCorePreset.INTERMEDIATE;
    private String cross86Preset = "default";
    private Callback<Integer> terminationCallback;
    private static final Object lock = new Object();
    private static Cross86Runtime activeCross86Runtime;
    private Cross86Runtime cross86Runtime;
    private final ContentsManager contentsManager;
    private final ContentProfile wineProfile;
    private Container container;
    private final Shortcut shortcut;

    public void setWineInfo(WineInfo wineInfo) {
        this.wineInfo = wineInfo;
    }
    public WineInfo getWineInfo() {
        return this.wineInfo;
    }

    private com.winlator.cmod.session.ShaderSession shaders;
    public void setShaderSession(com.winlator.cmod.session.ShaderSession value) { shaders = value; }
    private Runnable preload;
    public void setPreload(Runnable preload) { this.preload = preload; }

    public void setSurfaceFormat(String surfaceFormat) {
        this.surfaceFormat = surfaceFormat;
    }

    public Container getContainer() { return this.container; }
    public void setContainer(Container container) { this.container = container; }

    private ContentProfile resolveInstalledRuntimeProfile(ContentProfile.ContentType type, String version) {
        ContentProfile exact = contentsManager.getProfileByEntryName(type + "-" + version);
        if (exact != null && exact.remoteUrl == null) return exact;

        ContentProfile bestMatch = null;
        for (ContentProfile profile : contentsManager.getInstalledProfiles(type)) {
            String entryName = ContentsManager.getEntryName(profile);
            int separator = entryName.indexOf('-');
            String versionId = separator >= 0 ? entryName.substring(separator + 1) : profile.verName;
            if (version.equals(versionId) || version.equals(profile.verName)) {
                if (bestMatch == null || profile.verCode > bestMatch.verCode) bestMatch = profile;
            }
        }
        return bestMatch;
    }

    private boolean applyRuntimeContent(
            ContentProfile.ContentType type,
            String version,
            Context context,
            String bundledAsset,
            File destination) {
        ContentProfile profile = resolveInstalledRuntimeProfile(type, version);
        if (profile != null) return contentsManager.applyContent(profile);
        // FEX 2611 (from Ludashi 5.0) ships its Wine unixlibs too (usr/lib/wine/aarch64-unix):
        // the archive is laid out from the image's root.
        if (type == ContentProfile.ContentType.CONTENT_TYPE_FEXCORE && "2611".equals(version))
            destination = environment.getImageFs().getRootDir();
        return TarCompressorUtils.extract(
                TarCompressorUtils.Type.ZSTD,
                context,
                bundledAsset,
                destination);
    }

    private void extractBox64Files() {
        ImageFs imageFs = environment.getImageFs();
        Context context = environment.getContext();

        String box64Version = container.getBox64Version();

        if (shortcut != null)
            box64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());

        // Box64 0.4.2 is no longer bundled (0.4.5 is, from Ludashi 5.0): the standard path moves
        // to it unless 0.4.2 was installed as a package. WOWBox64 (arm64ec) has its own archive.
        boolean retiredBundledBox64 = "0.4.2".equals(box64Version)
                && resolveInstalledRuntimeProfile(ContentProfile.ContentType.CONTENT_TYPE_BOX64, box64Version) == null;
        if (retiredBundledBox64) box64Version = com.winlator.cmod.core.DefaultVersion.BOX64;

        Log.d("GuestProgramLauncherComponent", "box64Version: " + box64Version);

        File rootDir = imageFs.getRootDir();

        if (!box64Version.equals(container.getExtra("box64Version"))) {
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_BOX64,
                    box64Version,
                    context,
                    "box64/box64-" + box64Version + ".tzst",
                    rootDir);
            if (applied) {
                container.putExtra("box64Version", box64Version);
                container.saveData();
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply Box64 version " + box64Version);
            }
        }
        if (retiredBundledBox64 && box64Version.equals(container.getExtra("box64Version"))) {
            if ("0.4.2".equals(container.getBox64Version())) container.setBox64Version(box64Version);
            if (shortcut != null && "0.4.2".equals(shortcut.getExtra("box64Version", null))) {
                shortcut.putExtra("box64Version", box64Version);
                shortcut.saveData();
            }
            container.saveData();
        }

        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }
    }

    private String extractEmulatorsDlls() {
        Context context = environment.getContext();
        File rootDir = environment.getImageFs().getRootDir();
        File system32dir = new File(rootDir + "/home/xuser/.wine/drive_c/windows/system32");
        boolean containerDataChanged = false;

        String wowbox64Version = container.getBox64Version();
        String fexcoreVersion = container.getFEXCoreVersion();

        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        // FEX 2601 is no longer bundled (2611 is): containers on it move up unless it was installed as a package.
        boolean retiredBundledFex = "2601".equals(fexcoreVersion)
                && resolveInstalledRuntimeProfile(ContentProfile.ContentType.CONTENT_TYPE_FEXCORE, fexcoreVersion) == null;
        if (retiredBundledFex) {
            fexcoreVersion = com.winlator.cmod.core.DefaultVersion.FEXCORE;
            if ("2601".equals(container.getFEXCoreVersion())) { container.setFEXCoreVersion(fexcoreVersion); containerDataChanged = true; }
            if (shortcut != null && "2601".equals(shortcut.getExtra("fexcoreVersion", null))) {
                shortcut.putExtra("fexcoreVersion", fexcoreVersion);
                shortcut.saveData();
            }
        }

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);
        Log.d("GuestProgramLauncherComponent", "fexcoreVersion in use: " + fexcoreVersion);

        if (!wowbox64Version.equals(container.getExtra("box64Version"))) {
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_WOWBOX64,
                    wowbox64Version,
                    context,
                    "wowbox64/wowbox64-" + wowbox64Version + ".tzst",
                    system32dir);
            if (applied) {
                container.putExtra("box64Version", wowbox64Version);
                containerDataChanged = true;
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply WOWBox64 version " + wowbox64Version);
            }
        }

        ContentProfile fexcoreProfile = resolveInstalledRuntimeProfile(
                ContentProfile.ContentType.CONTENT_TYPE_FEXCORE, fexcoreVersion);
        boolean fexcoreFilesMissing = fexcoreProfile != null
                && !contentsManager.isContentApplied(fexcoreProfile);
        boolean bundledUnixlibs = fexcoreProfile == null && "2611".equals(fexcoreVersion);
        File unixlibDir = new File(rootDir, "usr/lib/wine/aarch64-unix");
        boolean bundledUnixlibsMissing = bundledUnixlibs
                && (!"2611-unixlibs".equals(container.getExtra("fexcoreBundledRevision"))
                || !new File(unixlibDir, "libarm64ecfex.so").isFile()
                || !new File(unixlibDir, "libwow64fex.so").isFile());
        boolean fexcoreReady = true;
        if (!fexcoreVersion.equals(container.getExtra("fexcoreVersion")) || fexcoreFilesMissing || bundledUnixlibsMissing) {
            if (fexcoreFilesMissing) {
                Log.w("GuestProgramLauncherComponent",
                        "FEXCore files are missing or incomplete; reapplying " + fexcoreVersion);
            }
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_FEXCORE,
                    fexcoreVersion,
                    context,
                    "fexcore/fexcore-" + fexcoreVersion + ".tzst",
                    system32dir);
            if (applied) {
                container.putExtra("fexcoreVersion", fexcoreVersion);
                if (bundledUnixlibs) container.putExtra("fexcoreBundledRevision", "2611-unixlibs");
                containerDataChanged = true;
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply FEXCore version " + fexcoreVersion);
                fexcoreReady = false;
            }
        }
        // The FEX unixlib slot (usr/lib/wine/aarch64-unix) is shared by every container, and Proton
        // builds with a FEX-unixlib loader (Bannerlator's GE / CachyOS / DroidDeck layers) load
        // whatever .so is there. A 2611 .so left from another container next to a DLL-only FEX
        // paired two FEX builds and crashed: keep the slot to this launch's FEX (as Bannerlator does).
        boolean wantsUnixlibs = bundledUnixlibs || hasUnixlib(fexcoreProfile);
        if (!wantsUnixlibs) {
            for (String name : new String[]{"libarm64ecfex.so", "libwow64fex.so"}) {
                File stale = new File(unixlibDir, name);
                if (stale.exists() && stale.delete())
                    Log.i("GuestProgramLauncherComponent", "removed FEX unixlib of another version: " + name);
            }
        }
        if (containerDataChanged) container.saveData();
        return fexcoreReady ? fexcoreVersion : "";
    }

    /** Whether an installed FEXCore package brings its own unixlib (.so) besides the DLLs. */
    private static boolean hasUnixlib(ContentProfile profile) {
        if (profile == null || profile.fileList == null) return false;
        for (ContentProfile.ContentFile f : profile.fileList) {
            String t = f.target != null ? f.target : f.source;
            if (t != null && t.endsWith(".so") && t.contains("fex")) return true;
        }
        return false;
    }

    public GuestProgramLauncherComponent(ContentsManager contentsManager, ContentProfile wineProfile, Shortcut shortcut) {
        this.contentsManager = contentsManager;
        this.wineProfile = wineProfile;
        this.shortcut = shortcut;
    }

    @Override
    public void start() {
        synchronized (lock) {
            String configured = shortcut == null ? container.getEmulator()
                    : shortcut.getExtra("emulator", container.getEmulator());
            String emulator = Cross86Runtime.launchEmulator(configured,
                    shortcut == null ? container.getWineVersion() : shortcut.getWineVersion(), wineInfo);
            boolean useCross86 = wineInfo.isArm64EC() && Cross86Runtime.selected(emulator);
            try {
                if (activeCross86Runtime != null) restoreActiveCross86();
                ImageFs imageFs = environment.getImageFs();
                Cross86Runtime runtime = new Cross86Runtime(
                        new File(imageFs.wineprefix).getCanonicalFile().toPath().resolve("drive_c/windows/system32"),
                        new File(imageFs.getRootDir(), "usr/lib/wine/aarch64-unix").getCanonicalFile().toPath());
                runtime.restore();

                String fexcoreVersion = "";
                if (useCross86) {
                    runtime.install(environment.getContext(), emulator);
                    cross86Runtime = runtime;
                    activeCross86Runtime = runtime;
                } else if (wineInfo.isArm64EC()) {
                    fexcoreVersion = extractEmulatorsDlls();
                } else {
                    extractBox64Files();
                }
                checkDependencies();
                if (preload != null) {
                    preload.run();
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Launch interrupted");
                }
                pid = execGuestProgram(fexcoreVersion, emulator);
                activeLauncher = pid > 0 ? this : null;
                if (pid < 0 && (shaders == null || !shaders.getAbortLaunch())) throw new IOException("Unable to start Wine guest process");
            } catch (IOException | RuntimeException e) {
                if (cross86Runtime != null && activeCross86Runtime == cross86Runtime) {
                    try {
                        restoreActiveCross86();
                    } catch (IOException restoreError) {
                        e.addSuppressed(restoreError);
                    }
                }
                throw new IllegalStateException("Unable to prepare guest translator", e);
            }
        }
    }

    private static void restoreActiveCross86() throws IOException {
        activeCross86Runtime.restore();
        activeCross86Runtime = null;
    }

    public void restoreCross86AfterShutdown() {
        synchronized (lock) {
            if (cross86Runtime == null || activeCross86Runtime != cross86Runtime) return;
            try {
                restoreActiveCross86();
            } catch (IOException e) {
                Log.e("GuestProgramLauncherComponent", "Unable to restore the previous translator", e);
            }
        }
    }

    private String checkDependencies() {
        String curlPath = environment.getImageFs().getRootDir().getPath() + "/usr/lib/libXau.so";
        String lddCommand = "ldd " + curlPath;

        StringBuilder output = new StringBuilder("Checking Curl dependencies...\n");

        try {
            java.lang.Process process = Runtime.getRuntime().exec(lddCommand);
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            BufferedReader errorReader = new BufferedReader(new InputStreamReader(process.getErrorStream()));

            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
            }
            while ((line = errorReader.readLine()) != null) {
                output.append(line).append("\n");
            }

            process.waitFor();
        } catch (Exception e) {
            output.append("Error running ldd: ").append(e.getMessage());
        }

        Log.d("CurlDeps", output.toString()); 
        return output.toString();
    }

    public void stopIfCurrent(int expectedPid) {
        synchronized (lock) {
            if (expectedPid > 0 && pid == expectedPid) stop();
        }
    }

    @Override
    public void stop() {
        synchronized (lock) {
            if (activeLauncher == this && pid > 0) {
                activeLauncher = null;
                Process.killProcess(pid);
                pid = -1;
            }
        }
    }

    private static String mergePreloadValue(String baseValue, String overrideValue) {
        if (overrideValue == null || overrideValue.isEmpty()) {
            return baseValue == null ? "" : baseValue;
        }
        if (baseValue == null || baseValue.isEmpty()) {
            return overrideValue;
        }
        if (overrideValue.equals(baseValue)) {
            return baseValue;
        }
        return baseValue + ":" + overrideValue;
    }
    private static String appendFirstExistingPreload(String ldPreload, File[] candidates) {
        for (File candidate : candidates) {
            if (candidate.exists()) {
                return mergePreloadValue(ldPreload, candidate.getAbsolutePath());
            }
        }
        return ldPreload;
   }

    private static void prepareGtaClock(EnvVars vars, String nativeLibDir, ImageFs imageFs) {
        boolean hasOffset = vars.has(GTA_CLOCK_OFFSET_ENV);
        if (!hasOffset && !vars.has(GTA_CLOCK_START_ENV)) return;

        File source = new File(nativeLibDir, "libfakeclock.so");
        File library = new File(imageFs.getLibDir(), source.getName());
        try {
            Files.copy(source.toPath(), library.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (!hasOffset) {
                // Wine clients and their existing wineserver must switch to the same wall clock.
                File state = File.createTempFile("gta-clock-", ".state", imageFs.getTmpDir());
                try (RandomAccessFile clock = new RandomAccessFile(state, "rw")) {
                    clock.setLength(Long.BYTES);
                }
                vars.put("YURN_GTA_TIME_STATE", state.getAbsolutePath());
            }
            vars.put("LD_PRELOAD", mergePreloadValue(vars.get("LD_PRELOAD"), library.getAbsolutePath()));
        } catch (IOException e) {
            Log.e("GuestLauncher", "Unable to prepare the GTA V clock hook", e);
        }
    }

    public Callback<Integer> getTerminationCallback() {
        return terminationCallback;
    }

    public void setTerminationCallback(Callback<Integer> terminationCallback) {
        this.terminationCallback = terminationCallback;
    }

    public String getGuestExecutable() {
        return guestExecutable;
    }

    public void setGuestExecutable(String guestExecutable) {
        this.guestExecutable = guestExecutable;
    }

    public String[] getBindingPaths() {
        return bindingPaths;
    }

    public void setBindingPaths(String[] bindingPaths) {
        this.bindingPaths = bindingPaths;
    }

    public EnvVars getEnvVars() {
        return envVars;
    }

    public void setEnvVars(EnvVars envVars) {
        this.envVars = envVars;
    }

    public String getBox64Preset() {
        return box64Preset;
    }

    public void setBox64Preset(String box64Preset) {
        this.box64Preset = box64Preset;
    }

    public void setFEXCorePreset (String fexcorePreset) { this.fexcorePreset = fexcorePreset; }
    public void setCross86Preset(String preset) { cross86Preset = preset; }

    // Bannerlator: update a new or repointed prefix before explorer. X11 is already up,
    // while Wayland uses the null display until the real desktop starts.
    private void updatePrefixBeforeSession(EnvVars guestEnv, String wineLauncher, File rootDir, ImageFs imageFs)
            throws IOException {
        File wineInf = new File(imageFs.getWinePath(), "share/wine/wine.inf");
        File stamp = new File(rootDir, ImageFs.WINEPREFIX + "/.update-timestamp");
        if (!wineInf.isFile() || !WinePrefixUpdate.needed(wineInf.lastModified() / 1000L,
                stamp.isFile() ? FileUtils.readString(stamp) : "")) return;
        EnvVars env = WinePrefixUpdate.environment(guestEnv, waylandRuntimeDir != null);
        Log.i("GuestLauncher", "Updating prefix before " + (waylandRuntimeDir == null ? "X11" : "Wayland"));
        ProcessBuilder pb = new ProcessBuilder(ProcessHelper.splitCommand(wineLauncher + " wineboot -h"))
                .directory(rootDir).redirectErrorStream(true).redirectOutput(new File("/dev/null"));
        pb.environment().clear();
        for (String name : env) pb.environment().put(name, env.get(name));
        java.lang.Process boot;
        try {
            boot = pb.start();
        } catch (IOException e) {
            Log.w("GuestLauncher", "Could not start wineboot, letting Wine update during launch", e);
            return;
        }
        try {
            if (boot.waitFor(180, java.util.concurrent.TimeUnit.SECONDS)) {
                Log.i("GuestLauncher", "wineboot exit code=" + boot.exitValue());
            } else {
                Log.w("GuestLauncher", "wineboot timed out");
                boot.destroyForcibly();
            }
            if (!WineShutdown.waitForExit(rootDir, 30_000) && !WineShutdown.sweep(rootDir, 3000))
                throw new IOException("Wine prefix updater is still active");
        } catch (InterruptedException stopped) {
            boot.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Wine prefix update interrupted", stopped);
        }
    }

    /** Wayland display backend: the compositor's runtime dir (its socket), or null for X11. */
    private String waylandRuntimeDir = null;
    public void setWaylandRuntimeDir(String dir) { this.waylandRuntimeDir = dir; }

    private int execGuestProgram(String fexcoreVersion, String emulator) throws IOException {
        Context context = environment.getContext();
        ImageFs imageFs = environment.getImageFs();
        File rootDir = imageFs.getRootDir();

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        com.winlator.cmod.session.SessionLogs logs = com.winlator.cmod.session.SessionLogs.resolve(preferences, shortcut);
        boolean openWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean shareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);

        if (openWithAndroidBrowser)
            this.envVars.put("WINE_OPEN_WITH_ANDROID_BROWSER", "1");
        if (shareAndroidClipboard) {
            this.envVars.put("WINE_FROM_ANDROID_CLIPBOARD", "1");
            this.envVars.put("WINE_TO_ANDROID_CLIPBOARD", "1");
        }

        EnvVars execEnvVars = new EnvVars();

        addBox64EnvVars(execEnvVars, logs.getBox64());
        if (Cross86Runtime.selected(emulator))
            execEnvVars.putAll(com.winlator.cmod.core.Cross86Presets.environment(context, cross86Preset, emulator));
        else
            execEnvVars.putAll(FEXCorePresetManager.getEnvVars(context, fexcorePreset));

        String renderer = GPUInformation.getRenderer(null, null);

        if (renderer.matches("(?is).*(mali|immortalis).*")) 
            execEnvVars.put("BOX64_MMAP32", "0");

        if (execEnvVars.get("BOX64_MMAP32").equals("1") && !wineInfo.isArm64EC()) {
            Log.d("GuestProgramLauncherComponent", "Disabling map memory placed");
            execEnvVars.put("WRAPPER_DISABLE_PLACED", "1");
        }

        execEnvVars.put("HOME", imageFs.home_path);
        execEnvVars.put("USER", ImageFs.USER);
        execEnvVars.put("TMPDIR", rootDir.getPath() + "/usr/tmp");
        execEnvVars.put("XDG_DATA_DIRS", rootDir.getPath() + "/usr/share");
        execEnvVars.put("LD_LIBRARY_PATH", rootDir.getPath() + "/usr/lib" + ":" + "/system/lib64");
        execEnvVars.put("XDG_CONFIG_DIRS", rootDir.getPath() + "/usr/etc/xdg");
        execEnvVars.put("GST_PLUGIN_PATH", rootDir.getPath() + "/usr/lib/gstreamer-1.0");
        execEnvVars.put("FONTCONFIG_PATH", rootDir.getPath() + "/usr/etc/fonts");
        execEnvVars.put("VK_LAYER_PATH", rootDir.getPath() + "/usr/share/vulkan/implicit_layer.d" + ":" + rootDir.getPath() + "/usr/share/vulkan/explicit_layer.d");
        execEnvVars.put("WRAPPER_LAYER_PATH", rootDir.getPath() + "/usr/lib");
        execEnvVars.put("WRAPPER_CACHE_PATH", rootDir.getPath() + "/usr/var/cache");
        execEnvVars.put("WINE_NO_DUPLICATE_EXPLORER", "1");
        execEnvVars.put("PREFIX", rootDir.getPath() + "/usr");
        execEnvVars.put("DISPLAY", ":0");
        if (waylandRuntimeDir != null) {
            // Wayland display backend: winewayland.drv talks to the embedded compositor's socket.
            execEnvVars.put("WAYLAND_DISPLAY", "wayland-0");
            execEnvVars.put("XDG_RUNTIME_DIR", waylandRuntimeDir);
            // winewayland.so needs libwayland-client / -egl / xkbcommon with the exact sonames the
            // layer ships in its lib/ (imagefs has versioned ones bionic rejects): the layer's lib/
            // goes first (Bannerlator's fix).
            execEnvVars.put("LD_LIBRARY_PATH", imageFs.getWinePath() + "/lib:" + rootDir.getPath() + "/usr/lib:/system/lib64");
            // The compositor creates its socket on its own thread once the surface is up.
            java.io.File socket = new java.io.File(waylandRuntimeDir, "wayland-0");
            for (int i = 0; i < 100 && !socket.exists(); i++) {
                try { Thread.sleep(50); } catch (InterruptedException ignored) { break; }
            }
            if (!socket.exists()) android.util.Log.w("GuestProgramLauncherComponent", "wayland: no socket at " + socket);
        }
        execEnvVars.put("WINE_DISABLE_FULLSCREEN_HACK", "1");
        execEnvVars.put("GST_PLUGIN_FEATURE_RANK", "ximagesink:3000");
        execEnvVars.put("ALSA_CONFIG_PATH", rootDir.getPath() + "/usr/share/alsa/alsa.conf" + ":" + rootDir.getPath() + "/usr/etc/alsa/conf.d/android_aserver.conf");
        execEnvVars.put("ALSA_PLUGIN_DIR", rootDir.getPath() + "/usr/lib/alsa-lib");
        execEnvVars.put("OPENSSL_CONF", rootDir.getPath() + "/usr/etc/tls/openssl.cnf");
        execEnvVars.put("SSL_CERT_FILE", rootDir.getPath() + "/usr/etc/tls/cert.pem");
        execEnvVars.put("SSL_CERT_DIR", rootDir.getPath() + "/usr/etc/tls/certs");
        execEnvVars.put("WINE_X11FORCEGLX", "1");
        execEnvVars.put("WINE_GST_NO_GL", "1");
        execEnvVars.put("SteamGameId", "0");
        execEnvVars.put("PROTON_AUDIO_CONVERT", "0");
        execEnvVars.put("PROTON_VIDEO_CONVERT", "0");
        execEnvVars.put("PROTON_DEMUX", "0");

        String winePath = imageFs.getWinePath() + "/bin";

        Log.d("GuestProgramLauncherComponent", "WinePath is " + winePath);

        execEnvVars.put("PATH", winePath + ":" +
                rootDir.getPath() + "/usr/bin");

        execEnvVars.put("ANDROID_SYSVSHM_SERVER", rootDir.getPath() + UnixSocketConfig.SYSVSHM_SERVER_PATH);

        String primaryDNS = "8.8.4.4";
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Service.CONNECTIVITY_SERVICE);
        if (connectivityManager.getActiveNetwork() != null) {
            ArrayList<InetAddress> dnsServers = new ArrayList<>(connectivityManager.getLinkProperties(connectivityManager.getActiveNetwork()).getDnsServers());
            primaryDNS = dnsServers.get(0).toString().substring(1);
        }
        execEnvVars.put("ANDROID_RESOLV_DNS", primaryDNS);
        execEnvVars.put("WINE_NEW_NDIS", "1");

        String ld_preload = "";

        if ((new File(imageFs.getLibDir(), "libandroid-sysvshm.so")).exists()){
            ld_preload = imageFs.getLibDir() + "/libandroid-sysvshm.so";
        }

        File fakeinputDest = new File(imageFs.getLibDir(), "libfakeinput.so");
        String nativeLibDir = environment.getContext().getApplicationInfo().nativeLibraryDir;
        File fakeinputSrc = new File(nativeLibDir, "libfakeinput.so");

        Log.d("GuestLauncher", "nativeLibDir: " + nativeLibDir);
        Log.d("GuestLauncher", "fakeinputSrc exists: " + fakeinputSrc.exists());
        Log.d("GuestLauncher", "fakeinputDest: " + fakeinputDest.getAbsolutePath());

        try {
            if (fakeinputSrc.exists()) {
                FileUtils.copy(fakeinputSrc, fakeinputDest);
                Log.d("GuestLauncher", "Copied libfakeinput.so to imagefs");
            } else {
                Log.e("GuestLauncher", "libfakeinput.so NOT FOUND in APK: " + fakeinputSrc.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e("GuestLauncher", "Failed to copy libfakeinput.so: " + e.getMessage());
            e.printStackTrace();
        }

        Log.d("GuestLauncher", "fakeinputDest exists after copy: " + fakeinputDest.exists());
        if (fakeinputDest.exists()) {
            if (!ld_preload.isEmpty()) ld_preload += ":";
            ld_preload += fakeinputDest.getAbsolutePath();
        }

        File[] jpegCandidates = new File[] {
            new File("/system/lib64/libjpeg.so"),
            new File("/system_ext/lib64/libjpeg.so"),
        };
        
        ld_preload = appendFirstExistingPreload(ld_preload, jpegCandidates);

        File[] cryptoCandidates = new File[] {
            new File("/system/lib64/libcrypto.so"),
            new File("/system_ext/lib64/libcrypto.so"),
            new File(imageFs.getLibDir(), "libcrypto.so.3"),
        };
        
        ld_preload = appendFirstExistingPreload(ld_preload, cryptoCandidates);

        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        devInputDir.mkdirs();
        File event0 = new File(devInputDir, "event0");
        if (!event0.exists()) {
                try { event0.createNewFile(); } catch (Exception e) {}
        }

        execEnvVars.put("FAKE_EVDEV_DIR", devInputDir.getAbsolutePath());
        execEnvVars.put("FAKE_EVDEV_VIBRATION", "1");

        // Force SSBS (arm64ec only, from Bannerlator): Wine's arm64 signal return rebuilds PSTATE from a
        // Windows CONTEXT and clears SSBS, so game threads ran with speculative store bypass disabled
        // (slow memory ordering; the big loss is on Oryon, Snapdragon 8 Elite). Layers with Wine's fix
        // (MR 12262) honour WINE_FORCE_SSBS; libssbs.so sets the bit back for the others.
        // The game's "1" / "0" overrides the container's; default on.
        if (wineInfo != null && wineInfo.isArm64EC()) {
            boolean forceSsbs = !"0".equals(container.getExtra("forceSsbs", "1"));
            if (shortcut != null) {
                String own = shortcut.getExtra("forceSsbs");
                if ("1".equals(own) || "0".equals(own)) forceSsbs = "1".equals(own);
            }
            forceSsbs = forceSsbs && GPUInformation.isAdrenoGPU(context);
            if (forceSsbs) {
                File ssbsSrc = new File(nativeLibDir, "libssbs.so");
                File ssbsDest = new File(imageFs.getLibDir(), "libssbs.so");
                try {
                    if (ssbsSrc.exists() && (!ssbsDest.exists() || ssbsDest.length() != ssbsSrc.length()))
                        FileUtils.copy(ssbsSrc, ssbsDest);
                } catch (Exception e) {
                    Log.e("GuestLauncher", "libssbs.so copy failed: " + e.getMessage());
                }
                if (ssbsDest.exists()) {
                    if (!ld_preload.isEmpty()) ld_preload += ":";
                    ld_preload += ssbsDest.getAbsolutePath();
                }
            }
            execEnvVars.put("WINE_FORCE_SSBS", forceSsbs ? "1" : "0");
            Log.d("GuestLauncher", "Force SSBS: " + (forceSsbs ? "on" : "off"));
        }

        execEnvVars.put("LD_PRELOAD", ld_preload);

        if (this.envVars.has("MANGOHUD")) {
            this.envVars.remove("MANGOHUD");
        }

        if (this.envVars.has("MANGOHUD_CONFIG")) {
            this.envVars.remove("MANGOHUD_CONFIG");
        }
        
        if (this.envVars != null) {
            execEnvVars.putAll(this.envVars);
        }
        // Resolve after presets, game fixes and user variables. WOWBox64 still uses FEX for x64.
        if (wineInfo.isArm64EC()) {
            boolean cross = Cross86Runtime.selected(emulator);
            String key = cross ? AvxMode.CROSS : AvxMode.FEX;
            String mode = AvxMode.resolve(container.getExtra(key, AvxMode.AUTO),
                    shortcut == null ? null : shortcut.getExtra(key));
            String variable = cross ? "CROSS86_GUEST_FEATURES" : "FEX_HOSTFEATURES";
            String original = execEnvVars.get(variable);
            String features = AvxMode.features(cross, mode, original);
            if (!features.equals(original)) {
                if (features.isEmpty()) execEnvVars.remove(variable);
                else execEnvVars.put(variable, features);
            }
            Log.d("GuestLauncher", "AVX " + mode + ", " + variable + "=" + features);
        }
        if (FexDiskCache.supports(fexcoreVersion) && !execEnvVars.has(FexDiskCache.VARIABLE)) {
            execEnvVars.put(FexDiskCache.VARIABLE, FexDiskCache.DEFAULT_VALUE);
        }
        prepareGtaClock(execEnvVars, nativeLibDir, imageFs);
        Log.d("GuestLauncher", "Final LD_PRELOAD: " + execEnvVars.get("LD_PRELOAD"));
        com.winlator.cmod.core.Fsr4NpuManager.prepareAndApply(
                context, imageFs, container, shortcut, execEnvVars);
        // MangoHud chosen as the HUD (session/MangoHud): its Vulkan layer with our config file.
        String mango = execEnvVars.get("YURN_MANGOHUD_CONFIGFILE");
        if (mango != null && !mango.isEmpty()) {
            execEnvVars.put("MANGOHUD", "1");
            execEnvVars.put("MANGOHUD_CONFIGFILE", mango);
            execEnvVars.remove("YURN_MANGOHUD_CONFIGFILE");
        }

        boolean useDisplayX = shortcut != null
                ? shortcut.getUseDisplayX()
                : container != null && container.getUseDisplayX();
        boolean trueDisplayX = shortcut != null
                ? shortcut.getTrueDisplayX()
                : container != null && container.getTrueDisplayX();
        execEnvVars.put("WRAPPER_SURFACE_FORMAT", surfaceFormat);
        if (useDisplayX) execEnvVars.put("DISPLAYX_SURFACE_FORMAT", surfaceFormat);
        else execEnvVars.remove("DISPLAYX_SURFACE_FORMAT");

        final String displayXLayer = "VK_LAYER_DISPLAYX_display_x";
        String enabledLayers = execEnvVars.get("VK_INSTANCE_LAYERS");
        if (useDisplayX && trueDisplayX) {
            execEnvVars.put("VK_INSTANCE_LAYERS", displayXLayer);
        } else {
            StringBuilder filteredLayers = new StringBuilder();
            if (enabledLayers != null && !enabledLayers.isEmpty()) {
                for (String layer : enabledLayers.split(":")) {
                    if (layer.isEmpty() || layer.equals(displayXLayer)) continue;
                    if (filteredLayers.length() > 0) filteredLayers.append(':');
                    filteredLayers.append(layer);
                }
            }
            if (filteredLayers.length() > 0) {
                execEnvVars.put("VK_INSTANCE_LAYERS", filteredLayers.toString());
            } else {
                execEnvVars.remove("VK_INSTANCE_LAYERS");
            }
        }

        if (Cross86Runtime.selected(emulator)) execEnvVars.put("HODLL", Cross86Runtime.WOW64_DLL);

        String command = "";
        String overriddenCommand = execEnvVars.get("GUEST_PROGRAM_LAUNCHER_COMMAND");
        if (!overriddenCommand.isEmpty()) {
            String[] parts = overriddenCommand.split(";");
            for (String part : parts)
                command += part + " ";
            command = command.trim();
        }
        else {
            if (wineInfo.isArm64EC()) {
                command = winePath + "/" + guestExecutable;
                if ("FEXCore".equalsIgnoreCase(emulator))
                    execEnvVars.put("HODLL", "libwow64fex.dll");
                else if (!Cross86Runtime.selected(emulator))
                    execEnvVars.put("HODLL", "wowbox64.dll");
            } else
                command = imageFs.getBinDir() + "/box64 " + guestExecutable;
        }

        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }

        String wineLauncher = wineInfo.isArm64EC() ? winePath + "/wine" : imageFs.getBinDir() + "/box64 wine";
        updatePrefixBeforeSession(execEnvVars, wineLauncher, rootDir, imageFs);

        if (!logs.getComponents().isEmpty())
            com.winlator.cmod.session.LogCatalog.get(context).applyTo(execEnvVars, logs);
        if (shaders != null) shaders.prepare(execEnvVars, rootDir);
        if (shaders != null && shaders.getAbortLaunch()) {
            if (terminationCallback != null) terminationCallback.call(-1);
            return -1;
        }
        if (Thread.currentThread().isInterrupted()) return -1;
        com.winlator.cmod.session.VulkanErrors.configure(context, execEnvVars);
        return launchGuest(command, execEnvVars.toStringArray(), rootDir, !overriddenCommand.isEmpty());
    }

    private int launchGuest(String command, String[] variables, File rootDir, boolean customCommand) {
        long started = android.os.SystemClock.elapsedRealtime();
        return ProcessHelper.exec(command, variables, rootDir, status -> {
            synchronized (lock) {
                if (activeLauncher != this) return;
                pid = -1;
                long elapsed = android.os.SystemClock.elapsedRealtime() - started;
                if (desktopStartup != null && sessionActive.getAsBoolean() &&
                        desktopStartup.claimRetry(guestExecutable, customCommand, elapsed)) {
                    // This is the process waiter. Keep the launcher owned until the sweep ends,
                    // so stop() cannot hand the prefix to another session during recovery.
                    String reason = "[YurNLator] Desktop exited before first frame, Wine code=" + status
                            + " after " + elapsed + " ms";
                    Log.w("GuestLauncher", reason);
                    sessionLog.accept(reason);
                    try {
                        // Allow an already queued frame or an explicit Exit to cancel recovery.
                        Thread.sleep(200);
                        if (desktopStartup.pending() && sessionActive.getAsBoolean() &&
                                WineShutdown.sweep(rootDir, 500) && desktopStartup.pending() && sessionActive.getAsBoolean()) {
                            pid = launchGuest(command, variables, rootDir, customCommand);
                            sessionLog.accept("[YurNLator] Desktop retry pid=" + pid);
                            if (pid > 0) return;
                        }
                    } catch (WineShutdown.ScanUnavailable unavailable) {
                        Log.w("GuestLauncher", "Skipping desktop retry", unavailable);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                activeLauncher = null;
            }
            if (terminationCallback != null) terminationCallback.call(status);
        });
    }

    private void addBox64EnvVars(EnvVars envVars, boolean enableLogs) {
        envVars.put("BOX64_NOBANNER", ProcessHelper.PRINT_DEBUG && enableLogs ? "0" : "1");
        envVars.put("BOX64_DYNAREC", "1");

        envVars.putAll(Box64PresetManager.getEnvVars("box64", environment.getContext(), box64Preset));
        envVars.put("BOX64_X11GLX", "1");
        envVars.put("BOX64_NORCFILES", "1");
    }

    public void suspendProcess() {
        synchronized (lock) {
            if (pid != -1) ProcessHelper.suspendProcess(pid);
        }
    }

    public void resumeProcess() {
        synchronized (lock) {
            if (pid != -1) ProcessHelper.resumeProcess(pid);
        }
    }
}
