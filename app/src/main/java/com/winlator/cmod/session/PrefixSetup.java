package com.winlator.cmod.session;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineStartMenuCreator;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xserver.ScreenInfo;

import java.io.File;

/**
 * YurNLator base, part 5: getting the Wine prefix ready for a launch, in one place (it was a chain
 * of methods inside the game screen). In order:
 *  1. display driver: X11, or Wayland (winex11.drv set aside so Wine can't fall back to it);
 *  2. image update: the common container pattern and system tweaks when the image changed;
 *  3. DirectX wrapper DLLs (DxWrapperFiles), checked on disk;
 *  4. Windows components (WinComponentFiles);
 *  5. desktop theme, start menu, drive letters (dosdevices), controller registry keys;
 *  6. Windows services for the startup selection.
 * Installation markers are saved immediately after each step succeeds so a failed step can retry.
 */
public final class PrefixSetup {
    private final Context context;
    private final ImageFs imageFs;
    private final WineInfo wineInfo;
    private final Container container;
    private final LaunchConfig launch;
    private final ScreenInfo screen;
    private final boolean wayland;
    private final OnExtractFileListener listener;
    private final DxWrapperFiles dx;

    public PrefixSetup(Context context, ImageFs imageFs, WineInfo wineInfo, Container container, LaunchConfig launch,
                       ScreenInfo screen, boolean wayland, OnExtractFileListener listener, DxWrapperFiles dx) {
        this.dx = dx;
        this.context = context;
        this.imageFs = imageFs;
        this.wineInfo = wineInfo;
        this.container = container;
        this.launch = launch;
        this.screen = screen;
        this.wayland = wayland;
        this.listener = listener;
    }

    /**
     * Runs every step. [wrapperId] is DxWrapperFiles.wrapperId(...) of this launch; [env] gets what
     * the steps need at run time (a ddraw wrapper's config file).
     */
    public boolean run(String wrapperId, EnvVars env) {
        setDisplayDriver();

        String imgVersion = String.valueOf(imageFs.getVersion());
        boolean imageReady = PrefixSetupStep.applyIfNeeded(
                container.getExtra("imgVersion").equals(imgVersion),
                () -> {
                    boolean extracted = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                            "container_pattern_common.tzst", imageFs.getRootDir());
                    if (!extracted) {
                        Log.e("PrefixSetup", "Failed to extract common prefix template");
                        return false;
                    }
                    if (!WineUtils.applySystemTweaks(context, wineInfo)) {
                        Log.e("PrefixSetup", "Failed to apply common Wine registry tweaks");
                        return false;
                    }
                    return true;
                },
                () -> saveImageVersion(imgVersion));
        if (!imageReady) return false;

        boolean dxAlreadyApplied = !dx.filesMissing(wrapperId)
                && wrapperId.equals(container.getExtra("dxwrapper"));
        boolean dxReady = PrefixSetupStep.applyIfNeeded(dxAlreadyApplied, () -> {
            if (dx.install(wrapperId, env)) return true;
            Log.e("PrefixSetup", "DXWrapper installation failed: " + wrapperId);
            return false;
        }, () -> saveMarker("dxwrapper", wrapperId));
        if (!dxReady) return false;

        String wincomponents = launch.getWinComponents();
        if (!WinComponentFiles.areApplied(container, wincomponents)
                && !WinComponentFiles.apply(context, imageFs, container, wincomponents, listener, dx::restoreOriginal)) {
            Log.e("PrefixSetup", "Windows Components installation failed");
            return false;
        }
        if (!wincomponents.equals(container.getExtra("wincomponents"))
                && !saveMarker("wincomponents", wincomponents)) return false;

        String desktopTheme = container.getDesktopTheme();
        boolean changed = false;
        if (!(desktopTheme + "," + screen).equals(container.getExtra("desktopTheme"))) {
            WineThemeManager.apply(context, new WineThemeManager.ThemeInfo(desktopTheme), screen);
            container.putExtra("desktopTheme", desktopTheme + "," + screen);
            changed = true;
        }

        WineStartMenuCreator.create(context, container);
        WineUtils.createDosdevicesSymlinks(container);
        WineFonts.ensure(imageFs, wineInfo);
        // comctl32 v6 assembly from this Wine build (TaskDialog on Wine 11, manifests on 9/10).
        CommonControlsV6.ensure(imageFs, wineInfo);

        boolean dinput = GamepadApi.dinputShown(launch);
        Log.i("PrefixSetup", "Gamepad API " + launch.getPadApi() + (launch.isUnityGame() ? " (Unity)" : "") + ": DirectInput " + (dinput ? "shown" : "hidden"));
        WineUtils.setJoystickRegistryKeys(container, dinput, true);

        String startup = launch.getStartupSelection();
        // ":rpc" = written since RpcSs stays on demand: older containers get the services again.
        if (!(startup + ":rpc").equals(container.getExtra("startupSelection"))) {
            WineUtils.changeServicesStatus(container, startup);
            container.putExtra("startupSelection", startup + ":rpc");
            changed = true;
        }
        if (changed && !container.saveData()) {
            Log.e("PrefixSetup", "Could not save prefix setup metadata");
            return false;
        }
        return true;
    }

    private boolean saveImageVersion(String version) {
        String oldImage = container.getExtra("imgVersion");
        String oldGraphics = container.getExtra("graphicsDriver");
        String oldTheme = container.getExtra("desktopTheme");
        container.putExtra("graphicsDriver", null);
        container.putExtra("desktopTheme", null);
        container.putExtra("imgVersion", version);
        if (container.saveData()) return true;
        restoreExtra("imgVersion", oldImage);
        restoreExtra("graphicsDriver", oldGraphics);
        restoreExtra("desktopTheme", oldTheme);
        Log.e("PrefixSetup", "Could not save common prefix template version");
        return false;
    }

    private boolean saveMarker(String key, String value) {
        String oldValue = container.getExtra(key);
        container.putExtra(key, value);
        if (container.saveData()) return true;
        restoreExtra(key, oldValue);
        Log.e("PrefixSetup", "Could not save setup marker " + key);
        return false;
    }

    private void restoreExtra(String key, String oldValue) {
        container.putExtra(key, oldValue.isEmpty() ? null : oldValue);
    }

    /** X11, or Wayland with winex11.drv set aside (renamed back when X11 is used again). */
    private void setDisplayDriver() {
        File userReg = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");
        try (WineRegistryEditor reg = new WineRegistryEditor(userReg)) {
            if (wayland) {
                reg.setStringValue("Software\\Wine\\Drivers", "Graphics", "wayland");
                reg.setStringValue("Software\\Wine\\Explorer", "Desktop", "shell");
                reg.setStringValue("Software\\Wine\\Explorer\\Desktops", "shell", String.valueOf(screen));
            } else if ("wayland".equals(reg.getStringValue("Software\\Wine\\Drivers", "Graphics", ""))) {
                reg.setStringValue("Software\\Wine\\Drivers", "Graphics", "x11");
                if ("shell".equals(reg.getStringValue("Software\\Wine\\Explorer", "Desktop", ""))) {
                    reg.removeValue("Software\\Wine\\Explorer", "Desktop");
                    reg.removeValue("Software\\Wine\\Explorer\\Desktops", "shell");
                }
            }
        } catch (Exception e) {
            Log.e("PrefixSetup", "wayland: registry", e);
        }
        if (wineInfo == null || wineInfo.path == null) return;
        for (String arch : new String[]{"aarch64-windows", "i386-windows", "x86_64-windows"}) {
            File drv = new File(wineInfo.path, "lib/wine/" + arch + "/winex11.drv");
            File bak = new File(wineInfo.path, "lib/wine/" + arch + "/winex11.drv.bak");
            if (wayland) { if (drv.exists() && !bak.exists()) drv.renameTo(bak); }
            else if (bak.exists() && !drv.exists()) bak.renameTo(drv);
        }
    }
}
