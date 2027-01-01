package com.winlator.cmod.session;

import android.content.Context;

import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;
import com.winlator.cmod.xserver.ScreenInfo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * YurNLator base, part 12: the game's own process: the launcher component (what Wine starts, the
 * container's drives, the Box64 / FEXCore presets, the Wayland runtime folder) and the environment
 * the launch adds (the game's fixes, the user's variables, OpenGL and the defaults). Moved out of
 * the game screen's setupXEnvironment.
 */
public final class GuestLaunch {
    private static final Pattern WINDOWS_PROGRAM_EXTENSION = Pattern.compile(
            "\\.(exe|bat|cmd|lnk|msi)(?=[\"\\s]|$)", Pattern.CASE_INSENSITIVE);

    private GuestLaunch() {}

    /** The launcher component; [log] gets what was launched (the session log's first lines). */
    public static GuestProgramLauncherComponent create(android.app.Activity context, ContentsManager contents, Container container,
                                                       Shortcut shortcut, String runtime, WineInfo wineInfo, LaunchConfig lc,
                                                       ScreenInfo screen, EnvVars overrides, boolean wayland,
                                                       String componentCommand, Consumer<String> log, Runnable onRdr2) {
        if (componentCommand == null) {
            String program = programName(shortcut != null ? shortcut.path : overrides.get("EXTRA_EXEC_ARGS"));
            if (isGtaVLauncher(program)) {
                long offsetSeconds = gtaStartEpoch() - Instant.now().getEpochSecond();
                overrides.put(GuestProgramLauncherComponent.GTA_CLOCK_OFFSET_ENV, offsetSeconds);
                log.accept("[YurNLator] GTA V wall clock starts on 2026-11-18 and advances normally");
            } else if (shortcut == null || program.endsWith(".bat") || program.endsWith(".cmd") || program.endsWith(".lnk")) {
                overrides.put(GuestProgramLauncherComponent.GTA_CLOCK_START_ENV, gtaStartEpoch());
            }
        }
        GuestProgramLauncherComponent launcher = new GuestProgramLauncherComponent(
                contents, contents.getProfileByEntryName(runtime), shortcut);
        launcher.setContainer(container);
        launcher.setWineInfo(wineInfo);

        ArrayList<String> fixMessages = new ArrayList<>();
        if (componentCommand == null) Rdr2LaunchFix.allowBuiltinVulkan(container, shortcut, fixMessages::add);
        String replacementExe = Rdr2LaunchFix.prepare(context, container,
                componentCommand == null ? shortcut : null, overrides, fixMessages::add);
        if (componentCommand == null) {
            if (shortcut != null && RendererPolicy.rdr2(programName(shortcut.path), replacementExe)) onRdr2.run();
            Rdr2LaunchFix.keepBuiltinVulkanForLaunch(container, shortcut, overrides, replacementExe, fixMessages::add);
        }
        String startCommand = componentCommand != null ? componentCommand
                : LaunchEnv.startCommand(shortcut, overrides, replacementExe);
        String guestExecutable = LaunchEnv.guestExecutable(screen, startCommand);
        launcher.setGuestExecutable(guestExecutable);
        // First line of the log: what was launched (and the shortcut's path), so a game that never
        // starts shows why (wrong folder, mangled path...).
        String ver = "";
        try { ver = " " + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        log.accept("[YurNLator" + ver + "] launch: " + guestExecutable);
        if (shortcut != null) log.accept("[YurNLator] shortcut path: " + shortcut.path);
        for (String message : fixMessages) log.accept("[YurNLator] " + message);
        log.accept("[YurNLator] Wine / Proton: " + runtime);
        log.accept("[YurNLator] gamepad: " + lc.getPadApi() + (lc.isUnityGame() ? ", Unity game" : "")
                + (GamepadApi.PC.equals(lc.getPadApi()) ? " -> PC (keyboard + mouse)" : " -> XInput" + (GamepadApi.dinputShown(lc) ? " + DirectInput" : " only")));
        // What actually runs the x86 code and with which settings: launched from the file manager
        // there is no shortcut, so only the container's emulator / preset / variables apply.
        try {
            log.accept("[YurNLator] " + emulatorLine(context, container, shortcut, wineInfo, lc));
            String cv = container.getEnvVars() != null ? container.getEnvVars().trim() : "";
            log.accept("[YurNLator] container variables: " + (cv.isEmpty() ? "none" : cv));
            if (shortcut != null) {
                String sv = shortcut.getExtra("envVars").trim();
                log.accept("[YurNLator] shortcut variables: " + (sv.isEmpty() ? "none" : sv));
                // Per-program DLL choices (game settings -> Expert: DLL for single programs).
                StringBuilder dov = new StringBuilder();
                for (ProgramDllOverrides.Entry e : ProgramDllOverrides.read(shortcut)) {
                    if (dov.length() > 0) dov.append(", ");
                    dov.append(e.getExe()).append(": ").append(e.getDll()).append('=').append(e.getMode().isEmpty() ? "disabled" : e.getMode());
                }
                log.accept("[YurNLator] program DLL overrides: " + (dov.length() == 0 ? "none" : dov));
            }
        } catch (Throwable t) { android.util.Log.w("GuestLaunch", "emulator line", t); }

        ArrayList<String> bindingPaths = new ArrayList<>();
        for (String[] drive : container.drivesIterator()) bindingPaths.add(drive[1]);
        launcher.setBindingPaths(bindingPaths.toArray(new String[0]));
        launcher.setBox64Preset(lc.getBox64Preset());
        launcher.setFEXCorePreset(lc.getFexcorePreset());
        launcher.setCross86Preset(lc.getCross86Preset());
        launcher.setWaylandRuntimeDir(wayland ? WaylandSession.runtimeDir(context).getPath() : null);
        return launcher;
    }

    /** "32-bit emulator: FEXCore 2611, preset X (FEX_...=...)" or the Box64 equivalent. */
    private static String emulatorLine(Context context, Container container, Shortcut shortcut,
                                       WineInfo wineInfo, LaunchConfig lc) {
        if (wineInfo == null || !wineInfo.isArm64EC())
            return "emulator: Box64 (whole Wine), preset " + lc.getBox64Preset();
        String emulator = com.winlator.cmod.core.Cross86Runtime.launchEmulator(lc.getEmulator(),
                    shortcut == null ? container.getWineVersion() : shortcut.getWineVersion(), wineInfo);
        if (com.winlator.cmod.core.Cross86Runtime.selected(emulator))
            return "x86 emulator: Cross86 " + com.winlator.cmod.core.Cross86Runtime.revision(emulator)
                    + " (experimental, 64-bit ARM64EC and 32-bit WoW64), preset " + lc.getCross86Preset()
                    + " (" + com.winlator.cmod.core.Cross86Presets.environment(context, lc.getCross86Preset(), emulator) + ")";
        if ("fexcore".equalsIgnoreCase(emulator)) {
            String ver = shortcut != null ? shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion()) : container.getFEXCoreVersion();
            EnvVars preset = com.winlator.cmod.fexcore.FEXCorePresetManager.getEnvVars(context, lc.getFexcorePreset());
            return "x86 emulator (64-bit games: FEXCore arm64ec; 32-bit: FEXCore) " + ver + ", preset " + lc.getFexcorePreset() + " (" + preset + ")";
        }
        String ver = shortcut != null ? shortcut.getExtra("box64Version", container.getBox64Version()) : container.getBox64Version();
        return "x86 emulator (64-bit games: FEXCore arm64ec; 32-bit: WOWBox64 " + ver + ", preset " + lc.getBox64Preset() + ")";
    }

    /** The variables the launch adds: game fixes, the user's own, OpenGL, then the defaults. */
    public static void environment(Context context, Container container, Shortcut shortcut, EnvVars envVars,
                                   String graphicsDriver, String cpuTopology, Consumer<String> log) {
        // Game-specific fixes in the game's own files (TLOU's address-space reservation).
        GameFixes.apply(context, container, shortcut, envVars, log);
        LaunchEnv.user(envVars, container, shortcut);
        OpenGLEnv.apply(envVars, graphicsDriver, container, shortcut);
        LaunchEnv.defaults(envVars, container, shortcut, cpuTopology);
    }

    private static long gtaStartEpoch() {
        return LocalDate.of(2026, 11, 18).atTime(LocalTime.NOON)
                .atZone(ZoneId.systemDefault()).toEpochSecond();
    }

    private static String programName(String command) {
        if (command == null) return "";
        String path = command.trim();
        int closingQuote = path.startsWith("\"") ? path.indexOf('"', 1) : -1;
        if (closingQuote > 0) {
            path = path.substring(1, closingQuote);
        } else {
            Matcher extension = WINDOWS_PROGRAM_EXTENSION.matcher(path);
            if (!extension.find()) return "";
            path = path.substring(0, extension.end());
        }
        int separator = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(separator + 1).trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isGtaVLauncher(String name) {
        return name.equals("playgtav.exe") || name.equals("gtavlauncher.exe") || name.equals("gta5.exe") ||
                name.equals("gtav.exe") || name.equals("playgtav_be.exe") || name.equals("gtav_be.exe") ||
                name.equals("gta5_be.exe");
    }
}
