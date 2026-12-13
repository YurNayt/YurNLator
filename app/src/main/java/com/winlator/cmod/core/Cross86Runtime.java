package com.winlator.cmod.core;

import android.content.Context;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class Cross86Runtime {
    public static final String EMULATOR = "Cross86";
    public static final String REVISION = "5d259ea1";
    public static final String WOW64_DLL = "cross86-wow64.dll";

    private static final String ASSET = "cross86/cross86-" + REVISION + ".tzst";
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
        return EMULATOR.equalsIgnoreCase(emulator);
    }

    public static boolean supported(String wineIdentifier) {
        return "proton-11.0-1-arm64ec".equalsIgnoreCase(wineIdentifier);
    }

    public static String effectiveEmulator(String emulator, String wineIdentifier) {
        return selected(emulator) && !supported(wineIdentifier) ? "FEXCore" : emulator;
    }

    public void install(Context context) throws IOException {
        Path staging = Files.createTempDirectory(context.getCacheDir().toPath(), "cross86-");
        try {
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, ASSET, staging.toFile())) {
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
