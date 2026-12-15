package com.winlator.cmod.core;

import android.content.Context;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Collections;
import java.util.Locale;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class Cross86Runtime {
    public static final String EMULATOR = "Cross86";
    private static final String LEGACY_REVISION = "5d259ea1";
    public static final List<String> REVISIONS = Collections.unmodifiableList(
            Arrays.asList(LEGACY_REVISION, "519096a9", "c250de87"));
    public static final String WOW64_DLL = "cross86-wow64.dll";

    private static final String ARM64EC_DLL = "cross86-arm64ec.dll";
    private static final String CACHE_SERVICE = "cross86-cache-service.exe";
    // The bundled Proton resolves this exact name for its 64-bit emulator.
    private static final String ARM64EC_SLOT = "libarm64ecfex.dll";
    private static final String BACKUP = ".yurn-cross86-original";
    private static final String ABSENT = ".yurn-cross86-absent";

    private final Path system32;
    private final Path unixlib;
    private final List<Path> targets;

    public Cross86Runtime(Path system32, Path unixlib) {
        this.system32 = system32;
        this.unixlib = unixlib;
        targets = Arrays.asList(
                system32.resolve(ARM64EC_SLOT), system32.resolve(WOW64_DLL), system32.resolve(CACHE_SERVICE),
                unixlib.resolve("libarm64ecfex.so"), unixlib.resolve("libwow64fex.so")
        );
    }

    public static boolean selected(String emulator) {
        return revision(emulator) != null;
    }

    public static String revision(String emulator) {
        if (EMULATOR.equalsIgnoreCase(emulator)) return LEGACY_REVISION;
        if (emulator == null || !emulator.regionMatches(true, 0, EMULATOR + ":", 0, EMULATOR.length() + 1)) return null;
        String revision = emulator.substring(EMULATOR.length() + 1).toLowerCase(Locale.ROOT);
        return (REVISIONS.contains(revision) || Cross86Import.local(revision)) ? revision : null;
    }

    public static String selection(String revision) {
        return (REVISIONS.contains(revision) || Cross86Import.local(revision)) ? EMULATOR + ":" + revision : EMULATOR;
    }

    public static Path importRoot(Context context) {
        return context.getFilesDir().toPath().resolve("cross86-imports");
    }

    public static List<String> revisions(Context context) {
        List<String> revisions = new ArrayList<>(REVISIONS);
        java.io.File[] dirs = importRoot(context).toFile().listFiles();
        if (dirs != null) {
            Arrays.sort(dirs);
            for (java.io.File dir : dirs) {
                if (Cross86Import.local(dir.getName()) && Cross86Import.complete(dir.toPath()))
                    revisions.add(dir.getName());
            }
        }
        return revisions;
    }

    public static boolean supported(String wineIdentifier) {
        if (wineIdentifier == null) return false;
        // Content entries wrap the Valve name in "<type>-<name>-<version code>".
        String name = wineIdentifier.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return name.matches("(?:(?:wine|proton)-)?(?:valve[- ]+)?proton[- ]+11(?:[.-][0-9]+)*[- ]+arm64ec(?:-v[0-9]+|[- ]*\\(v[0-9]+\\))?(?:-[0-9]+)?");
    }

    /** WineInfo normalizes away catalog flavors. Check the original name as well as the loaded ABI. */
    public static String launchEmulator(String emulator, String entry, WineInfo wine) {
        boolean valid = wine.isArm64EC() && (wine.version.equals("11") || wine.version.startsWith("11."));
        return effectiveEmulator(emulator, valid ? entry : null);
    }

    public static String effectiveEmulator(String emulator, String wineIdentifier) {
        if (emulator != null && (EMULATOR.equalsIgnoreCase(emulator)
                || emulator.regionMatches(true, 0, EMULATOR + ":", 0, EMULATOR.length() + 1))) {
            return selected(emulator) && supported(wineIdentifier) ? emulator : "FEXCore";
        }
        return emulator;
    }

    public void install(Context context, String emulator) throws IOException {
        String revision = revision(emulator);
        if (revision == null) throw new IOException("Unknown Cross86 build: " + emulator);
        if (Cross86Import.local(revision)) {
            install(importRoot(context).resolve(revision));
            return;
        }
        String asset = "cross86/cross86-" + revision + ".tzst";
        Path staging = Files.createTempDirectory(context.getCacheDir().toPath(), "cross86-");
        try {
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, staging.toFile())) {
                throw new IOException("Unable to unpack Cross86");
            }
            install(staging);
        } finally {
            FileUtils.delete(staging.toFile());
        }
    }

    void install(Path staging) throws IOException {
        for (String file : Arrays.asList(ARM64EC_DLL, WOW64_DLL, CACHE_SERVICE)) {
            Path source = staging.resolve(file);
            if (!Files.isRegularFile(source) || Files.size(source) == 0) {
                throw new IOException("Missing Cross86 file: " + file);
            }
        }
        try {
            // Cross86 must not be paired with FEX's Unix companion libraries.
            replace(unixlib.resolve("libarm64ecfex.so"), null);
            replace(unixlib.resolve("libwow64fex.so"), null);
            replace(system32.resolve(WOW64_DLL), staging.resolve(WOW64_DLL));
            replace(system32.resolve(CACHE_SERVICE), staging.resolve(CACHE_SERVICE));
            replace(system32.resolve(ARM64EC_SLOT), staging.resolve(ARM64EC_DLL));
        } catch (IOException e) {
            try {
                restore();
            } catch (IOException restoreError) {
                e.addSuppressed(restoreError);
            }
            throw e;
        }
    }

    public void restore() throws IOException {
        List<IOException> failures = new ArrayList<>();
        for (Path destination : targets) {
            try {
                Path backup = sibling(destination, BACKUP);
                Path absent = sibling(destination, ABSENT);
                if (Files.exists(backup, NOFOLLOW_LINKS)) {
                    Files.move(backup, destination, ATOMIC_MOVE, REPLACE_EXISTING);
                } else if (Files.exists(absent, NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(destination);
                    Files.delete(absent);
                }
            } catch (IOException e) {
                failures.add(e);
            }
        }
        if (!failures.isEmpty()) {
            IOException first = failures.remove(0);
            failures.forEach(first::addSuppressed);
            throw first;
        }
    }

    private static void replace(Path destination, Path source) throws IOException {
        if (Files.exists(destination, NOFOLLOW_LINKS)) {
            Files.move(destination, sibling(destination, BACKUP), ATOMIC_MOVE);
        } else if (source != null) {
            Files.createFile(sibling(destination, ABSENT));
        }
        if (source == null) return;

        Path temporary = Files.createTempFile(destination.getParent(), ".cross86-", ".tmp");
        try {
            Files.copy(source, temporary, REPLACE_EXISTING);
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path sibling(Path path, String suffix) {
        return path.resolveSibling(path.getFileName() + suffix);
    }
}
