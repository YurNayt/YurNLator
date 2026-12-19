package com.winlator.cmod.contents;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GpuProfileManager;
import com.winlator.cmod.core.GpuVendor;
import com.winlator.cmod.core.TarCompressorUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.regex.Pattern;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

/** Automatic guest driver for Mali generations supported by the bundled PanVK release. */
public final class AutoMaliDriver {
    public static final String ID = "auto-mali";
    public static final String VERSION = "26.3.1";
    private static final String PACKAGE = "panvk-kbase-v" + VERSION;
    private static final String LIBRARY = "libvulkan_panfrost.so";
    private static final long LIBRARY_SIZE = 34850936;
    private static final Pattern SUPPORTED_MODELS = Pattern.compile(
            "\\b(?:g52|g57|g72|g77|g78|g310|g510|g610|g615|g710|g715|g720|g725|g925|g1)\\b",
            Pattern.CASE_INSENSITIVE);

    private AutoMaliDriver() {}

    public static boolean supported(Context context) {
        com.winlator.cmod.core.DetectedGpu gpu = GpuProfileManager.detect(context);
        return Build.VERSION.SDK_INT >= 29 && gpu.getVendor() == GpuVendor.ARM
                && supportsModel(gpu.getRenderer());
    }

    static boolean supportsModel(String renderer) {
        return SUPPORTED_MODELS.matcher(renderer).find();
    }

    public static synchronized String resolve(Context context) {
        if (!supported(context)) return DefaultVersion.WRAPPER;
        AdrenotoolsManager drivers = new AdrenotoolsManager(context);
        File destination = new File(drivers.getDriverPath(PACKAGE));
        if (complete(destination) && LIBRARY.equals(drivers.getLibraryName(PACKAGE))) return PACKAGE;
        File staging = null;
        try {
            staging = Files.createTempDirectory(context.getCacheDir().toPath(), "panvk-").toFile();
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                    drivers.getAssetPath(PACKAGE), staging) || !complete(staging))
                throw new IOException("Incomplete PanVK archive");
            if (destination.exists()) FileUtils.delete(destination);
            Files.move(staging.toPath(), destination.toPath(), ATOMIC_MOVE);
            Log.i("AutoMaliDriver", "Installed " + PACKAGE);
            return PACKAGE;
        } catch (IOException | RuntimeException e) {
            Log.w("AutoMaliDriver", "Using the system driver after PanVK installation failed", e);
            return DefaultVersion.WRAPPER;
        } finally {
            if (staging != null) FileUtils.delete(staging);
        }
    }

    private static boolean complete(File directory) {
        File library = new File(directory, LIBRARY);
        File meta = new File(directory, "meta.json");
        return library.isFile() && library.length() == LIBRARY_SIZE && meta.isFile() && meta.length() > 0;
    }
}
