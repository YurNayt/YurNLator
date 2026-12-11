package com.winlator.cmod.session;

import android.content.Context;

import com.winlator.cmod.BuildConfig;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.GameFiles;
import com.winlator.cmod.core.ShortcutCommand;
import com.winlator.cmod.core.WineRegistryEditor;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;

final class Rdr2LaunchFix {
    private static final String LAUNCHER = "Launcher.exe";
    private static final String GAME = "RDR2.exe";
    private static final String DLL = "dcomp.dll";
    private static final String INSTALLED_MARKER = "dcomp.dll.yurnlator-rdr2";
    private static final int HOOK_SIZE = 8704;
    private static final String LAUNCHER_DIGEST = "ffcd210c6a1cbabb289bfeaaa4239f5c2be022f076cef58664448d2c4833263e";
    private static final String HOOK_ASSET = "gamefixes/rdr2_dcomp.dll";
    private static final String HOOK_DIGEST = "3d4ef510fdb1f3a00e2f6dfdf54f0c5e5dba7987589251b18e6dd08c0c7223c6";
    // The previously distributed diagnostic hook has the same launcher fingerprint.
    private static final String DIAGNOSTIC_HOOK_DIGEST = "84af4157cf2704d152ac91a7856b911302e33e34b6e2a0309bdf3b0cac6cf242";
    private static final String MARKER_KEY = "Software\\YurNLator\\Rdr2LaunchFix";
    private static final Pattern SHORTCUT_PATH = Pattern.compile(
            "^\"?([A-Za-z]:[\\\\/](?:[^\"\r\n]*?[\\\\/])?)(?:RDR2|Launcher)\\.exe(?=\"|\\s|$)",
            Pattern.CASE_INSENSITIVE);

    private Rdr2LaunchFix() {}

    /** wineboot can overwrite the AppDefaults rule on a fresh prefix before RDR2 starts. */
    static void keepBuiltinVulkanForLaunch(Container container, Shortcut shortcut, EnvVars overrides,
                                           String replacementExe, Consumer<String> log) {
        if (shortcut == null) return;
        String executable = ShortcutCommand.parse(shortcut.path).executable.replace('\\', '/');
        String name = executable.substring(executable.lastIndexOf('/') + 1);
        if (!GAME.equalsIgnoreCase(name) && !LAUNCHER.equalsIgnoreCase(replacementExe)) return;
        boolean usesBuiltin = ProgramDllOverrides.read(shortcut).stream().anyMatch(entry ->
                GAME.equalsIgnoreCase(entry.getExe())
                        && ("vulkan-1".equalsIgnoreCase(entry.getDll()) || "*vulkan-1".equalsIgnoreCase(entry.getDll()))
                        && "builtin".equalsIgnoreCase(entry.getMode()));
        if (!usesBuiltin) return;

        EnvVars env = new EnvVars();
        LaunchEnv.user(env, container, shortcut);
        env.putAll(overrides);
        String existing = env.get("WINEDLLOVERRIDES").trim();
        if (hasEnvironmentOverride(existing, "vulkan-1")) return;
        overrides.put("WINEDLLOVERRIDES", (existing.isEmpty() ? "" : existing + ";") + "vulkan-1=b");
        log.accept("RDR2: using Wine's vulkan-1 for this launch, including first prefix initialization");
    }

    /** Native-only Vulkan in an old prefix can prevent RDR2's imports from loading at all. */
    static void allowBuiltinVulkan(Container container, Shortcut shortcut, Consumer<String> log) {
        if (shortcut != null) {
            String executable = ShortcutCommand.parse(shortcut.path).executable.replace('\\', '/');
            String name = executable.substring(executable.lastIndexOf('/') + 1);
            if (!GAME.equalsIgnoreCase(name) && !LAUNCHER.equalsIgnoreCase(name)) return;
            for (ProgramDllOverrides.Entry entry : ProgramDllOverrides.read(shortcut)) {
                if (GAME.equalsIgnoreCase(entry.getExe()) &&
                        ("vulkan-1".equalsIgnoreCase(entry.getDll()) || "*vulkan-1".equalsIgnoreCase(entry.getDll()))) return;
            }
        }

        File registry = new File(container.getRootDir(), ".wine/user.reg");
        if (!registry.isFile()) return;
        WineRegistryEditor reg = new WineRegistryEditor(registry);
        boolean changed = false;
        try (WineRegistryEditor editor = reg) {
            for (String module : new String[]{"vulkan-1", "*vulkan-1"}) {
                String mode = editor.getStringValue(key(GAME), module, "").trim();
                if (mode.equalsIgnoreCase("n") || mode.equalsIgnoreCase("native")) {
                    editor.setStringValue(key(GAME), module, "native,builtin");
                    changed = true;
                }
            }
        } catch (RuntimeException e) {
            log.accept("RDR2: could not check Vulkan DLL load order: " + e.getMessage());
            return;
        }
        if (changed) {
            log.accept(reg.wasSuccessful()
                    ? "RDR2: vulkan-1 now falls back to Wine's builtin DLL if native is unavailable"
                    : "RDR2: could not save the Vulkan DLL fallback");
        }
    }

    static synchronized String prepare(Context context, Container container, Shortcut shortcut,
                                       EnvVars overrides, Consumer<String> log) {
        if (!BuildConfig.DEV_FEATURES) return null;
        File registry = new File(container.getRootDir(), ".wine/user.reg");
        if (!registry.isFile()) return null;

        try (WineRegistryEditor reg = new WineRegistryEditor(registry)) {
            clearOverride(reg, LAUNCHER, "native,builtin");
            clearOverride(reg, GAME, "builtin");

            Matcher windowsPath = SHORTCUT_PATH.matcher(shortcut == null ? "" : shortcut.path.trim());
            if (!windowsPath.find()) return null;
            File executable = GameFiles.executable(shortcut);
            if (executable == null || (!executable.getName().equalsIgnoreCase(GAME)
                    && !executable.getName().equalsIgnoreCase(LAUNCHER))) return null;

            File directory = executable.getParentFile();
            File launcher = findFile(directory, LAUNCHER);
            if (launcher == null || findFile(directory, GAME) == null
                    || !matches(launcher, 591872, LAUNCHER_DIGEST)) {
                removeInstalledHook(directory.toPath());
                log.accept("RDR2: compatibility hook requires the verified Launcher.exe beside RDR2.exe");
                return null;
            }

            EnvVars env = new EnvVars();
            LaunchEnv.user(env, container, shortcut);
            env.putAll(overrides);
            if (hasEnvironmentOverride(env.get("WINEDLLOVERRIDES"), "dcomp")) {
                log.accept("RDR2: compatibility hook skipped because WINEDLLOVERRIDES sets dcomp");
                return null;
            }

            // Wine matches AppDefaults by EXE basename, so also scope the rule to the full DLL path.
            String module = windowsPath.group(1).replace('/', '\\') + "dcomp";
            if (!canSetOverride(reg, LAUNCHER, module, "native,builtin")
                    || !canSetOverride(reg, GAME, module, "builtin")) {
                log.accept("RDR2: compatibility hook skipped because the Wine prefix has a different dcomp rule");
                return null;
            }

            File hook = findFile(directory, DLL);
            if (hook == null) {
                installHook(context, directory.toPath());
            } else if (!matches(hook, HOOK_SIZE, HOOK_DIGEST) && !matches(hook, 10240, DIAGNOSTIC_HOOK_DIGEST)) {
                log.accept("RDR2: compatibility hook skipped because the folder contains a different dcomp.dll");
                return null;
            }

            setOverride(reg, LAUNCHER, module, "native,builtin");
            setOverride(reg, GAME, module, "builtin");
            log.accept("RDR2: verified launcher selected; dcomp is native for Launcher.exe and builtin for RDR2.exe");
            return launcher.getName();
        } catch (IOException | RuntimeException e) {
            log.accept("RDR2: compatibility hook setup failed: " + e.getMessage());
            return null;
        }
    }

    private static File findFile(File directory, String name) throws IOException {
        File[] files = directory.listFiles((dir, entry) -> entry.equalsIgnoreCase(name));
        if (files == null || files.length > 1 || (files.length == 1 && !files[0].isFile())) {
            throw new IOException("Unable to resolve " + name + " uniquely in " + directory);
        }
        return files.length == 0 ? null : files[0];
    }

    private static boolean matches(File file, long size, String expected) throws IOException {
        if (file.length() != size) return false;
        return matches(Files.readAllBytes(file.toPath()), expected);
    }

    private static boolean matches(byte[] bytes, String expected) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return expected.contentEquals(hex);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void installHook(Context context, Path directory) throws IOException {
        byte[] binary;
        try (InputStream input = context.getAssets().open(HOOK_ASSET)) {
            binary = new byte[HOOK_SIZE];
            int count = 0;
            while (count < binary.length) {
                int read = input.read(binary, count, binary.length - count);
                if (read < 0) break;
                count += read;
            }
            if (count != binary.length || input.read() != -1 || !matches(binary, HOOK_DIGEST)) {
                throw new IOException("Unexpected bundled dcomp.dll");
            }
        }

        Path temporary = Files.createTempFile(directory, ".yurnlator-rdr2-", ".tmp");
        Path marker = directory.resolve(INSTALLED_MARKER);
        try {
            Files.write(temporary, binary);
            if (!Files.isRegularFile(marker)) Files.createFile(marker);
            try {
                Files.move(temporary, directory.resolve(DLL));
            } catch (IOException e) {
                Files.deleteIfExists(marker);
                throw e;
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void removeInstalledHook(Path directory) throws IOException {
        Path marker = directory.resolve(INSTALLED_MARKER);
        if (!Files.isRegularFile(marker)) return;
        File hook = directory.resolve(DLL).toFile();
        if (matches(hook, HOOK_SIZE, HOOK_DIGEST)) Files.delete(hook.toPath());
        Files.delete(marker);
    }

    private static boolean hasEnvironmentOverride(String value, String dll) {
        if (value == null) return false;
        for (String group : value.split(";")) {
            for (String name : group.split("=", 2)[0].split(",")) {
                String module = name.trim().replace('/', '\\');
                String base = module.substring(module.lastIndexOf('\\') + 1);
                String normalized = base.startsWith("*") ? base.substring(1) : base;
                if (base.equals("*") || normalized.equalsIgnoreCase(dll)
                        || normalized.equalsIgnoreCase(dll + ".dll")) return true;
            }
        }
        return false;
    }

    private static String key(String exe) {
        return "Software\\Wine\\AppDefaults\\" + exe + "\\DllOverrides";
    }

    private static boolean canSetOverride(WineRegistryEditor reg, String exe, String module, String value) {
        for (String name : new String[]{module, "*dcomp", "dcomp"}) {
            String existing = reg.getStringValue(key(exe), name);
            if (existing == null) continue;
            String normalized = existing.toLowerCase(Locale.ROOT).replace(" ", "");
            if (normalized.equals("b")) normalized = "builtin";
            if (normalized.equals("n,b")) normalized = "native,builtin";
            if (!value.equals(normalized)) return false;
        }
        return true;
    }

    private static void setOverride(WineRegistryEditor reg, String exe, String module, String value) {
        if (reg.getStringValue(key(exe), module) != null) return;
        reg.setStringValue(key(exe), module, value);
        reg.setStringValue(MARKER_KEY, exe, Base64.getEncoder().encodeToString(module.getBytes(UTF_8)));
    }

    private static void clearOverride(WineRegistryEditor reg, String exe, String value) {
        String encoded = reg.getStringValue(MARKER_KEY, exe);
        if (encoded == null) return;
        String module = new String(Base64.getDecoder().decode(encoded), UTF_8);
        if (value.equals(reg.getStringValue(key(exe), module))) reg.removeValue(key(exe), module);
        reg.removeValue(MARKER_KEY, exe);
    }
}
