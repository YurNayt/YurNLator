package com.winlator.cmod.session;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.xenvironment.ImageFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * YurNLator base, part 4: Windows components (Builtin = Wine's DLLs, Native = Microsoft's) and the
 * audio driver in the prefix, moved out of the game screen.
 *
 * Components are compared by name with what the prefix had, not position by position: the old code
 * walked both lists in step and threw when the new list had a component the old one didn't.
 */
public final class WinComponentFiles {
    private static final String TAG = "WinComponentFiles";

    private WinComponentFiles() {}

    private static final String PROGRESS_FILE = ".wincomponents-progress.json";

    private static final class ProgressSnapshot {
        final HashMap<String, String> values = new HashMap<>();
        final java.util.HashSet<String> active = new java.util.HashSet<>();
        boolean trusted = true;
        boolean needsUpgrade;
    }

    private static File progressFile(Container container) {
        return progressFile(container.getRootDir());
    }

    static File progressFile(File containerRoot) {
        // Container.getRootDir() is home/xuser-<id>, while ImageFs.WINEPREFIX is rooted at
        // ImageFS and resolves through the active xuser symlink. The container's own prefix is
        // therefore directly below its root directory.
        return new File(containerRoot, ".wine/" + PROGRESS_FILE);
    }

    private static ProgressSnapshot readProgress(Container container) {
        ProgressSnapshot snapshot = new ProgressSnapshot();
        File file = progressFile(container);
        if (!file.exists()) return snapshot;
        try {
            JSONObject json = new JSONObject(FileUtils.readString(file));
            if (json.has("version")) {
                if (json.optInt("version", -1) != 2) throw new org.json.JSONException("Unknown progress version");
                JSONObject components = json.getJSONObject("components");
                for (java.util.Iterator<String> keys = components.keys(); keys.hasNext(); ) {
                    String id = keys.next();
                    String value = components.optString(id, "");
                    if ("0".equals(value) || "1".equals(value)
                            || "pending:0".equals(value) || "pending:1".equals(value)) {
                        snapshot.values.put(id, value);
                    } else throw new org.json.JSONException("Invalid component state");
                }
                org.json.JSONArray active = json.getJSONArray("active");
                for (int i = 0; i < active.length(); i++) snapshot.active.add(active.getString(i));
            } else {
                snapshot.needsUpgrade = true;
                // Version 1 was a flat component->value map. It had no membership data, so
                // successful values are initially considered active; apply() reconciles the
                // selected set and persists the new version before installing anything.
                for (java.util.Iterator<String> keys = json.keys(); keys.hasNext(); ) {
                    String id = keys.next();
                    String value = json.optString(id, "");
                    if ("0".equals(value) || "1".equals(value)
                            || "pending:0".equals(value) || "pending:1".equals(value)) {
                        snapshot.values.put(id, value);
                    } else throw new org.json.JSONException("Invalid legacy component state");
                }
                snapshot.active.addAll(WinComponentsProgress.activeFromLegacyProgress(snapshot.values));
            }
        } catch (Exception e) {
            snapshot.trusted = false;
            snapshot.values.clear();
            snapshot.active.clear();
            Log.w(TAG, "Could not read trusted per-component progress; unverified components will be retried", e);
        }
        return snapshot;
    }

    public static boolean areApplied(Container container, String wanted) {
        ProgressSnapshot progress = readProgress(container);
        // Before per-component progress existed, PrefixSetup stored the selected list in
        // extraData.wincomponents. Preserve that established state for existing prefixes instead
        // of extracting/replacing their DLLs again on the first launch after upgrading the app.
        // Freshly copied prefixes have this marker cleared by ContainerSettingsCopy, so they
        // still install their selected components normally.
        if (!progressFile(container).exists()) {
            String legacy = container.getExtra("wincomponents");
            Map<String, String> desired = WinComponentsProgress.parseList(wanted);
            if (!legacy.isEmpty() && desired.equals(WinComponentsProgress.parseList(legacy))) {
                java.util.HashSet<String> active = new java.util.HashSet<>(desired.keySet());
                if (saveProgress(progressFile(container), desired, active)) {
                    Log.i(TAG, "Adopted existing Windows component marker without reinstalling files");
                    return true;
                }
            }
        }
        return progress.trusted && !progress.needsUpgrade
                && WinComponentsProgress.allApplied(wanted, progress.values, progress.active);
    }

    /**
     * Applies each changed or unverified component independently. Its success is persisted before
     * moving on, so a failed component remains pending while successful components are not repeated.
     */
    public static boolean apply(Context context, ImageFs imageFs, Container container, String wanted,
                                OnExtractFileListener listener, RestoreOriginal restoreOriginal) {
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");
        File systemRegFile = new File(rootDir, ImageFs.WINEPREFIX + "/system.reg");
        final JSONObject dllLists;
        try {
            dllLists = new JSONObject(FileUtils.readString(context, "wincomponents/wincomponents.json"));
        } catch (Exception e) {
            Log.e(TAG, "Could not read Windows component DLL list", e);
            return false;
        }

        ProgressSnapshot snapshot = readProgress(container);
        return WinComponentsProgress.applyPending(wanted, snapshot.values, snapshot.active, snapshot.needsUpgrade,
                (id, value) -> applyComponent(context, container, id, value, dllLists,
                        windowsDir, systemRegFile, listener, restoreOriginal),
                (installed, active) -> saveProgress(progressFile(container), installed, active));
    }

    private static boolean applyComponent(Context context, Container container, String id, String value,
                                          JSONObject dllLists, File windowsDir, File systemRegFile,
                                          OnExtractFileListener listener, RestoreOriginal restoreOriginal) {
        boolean useNative = value.equals("1");
        ArrayList<String> builtinDlls = new ArrayList<>();
        try {
            boolean success = true;
            if (useNative) {
                success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                        "wincomponents/" + id + ".tzst", windowsDir, listener);
            } else {
                JSONArray names = dllLists.optJSONArray(id);
                if (names == null) {
                    Log.e(TAG, "Missing DLL list for Windows component " + id);
                    return false;
                }
                for (int i = 0; i < names.length(); i++) {
                    String name = names.getString(i);
                    builtinDlls.add(name.endsWith(".exe") ? name : name + ".dll");
                }
            }

            Log.d(TAG, "wincomponent " + id + " -> " + (useNative ? "native" : "builtin"));
            success &= WineUtils.overrideWinComponentDlls(context, container, id, useNative);
            success &= WineUtils.setWinComponentRegistryKeys(systemRegFile, id, useNative, context);
            if (!builtinDlls.isEmpty()) success &= restoreOriginal.restore(builtinDlls.toArray(new String[0]));
            if (!success) Log.e(TAG, "Windows component was not fully applied: " + id);
            return success;
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply Windows component " + id, e);
            return false;
        }
    }

    private static boolean saveProgress(File file, Map<String, String> installed, java.util.Set<String> active) {
        JSONObject json = new JSONObject();
        try {
            JSONObject components = new JSONObject();
            for (Map.Entry<String, String> entry : installed.entrySet()) components.put(entry.getKey(), entry.getValue());
            org.json.JSONArray activeIds = new org.json.JSONArray();
            for (String id : active) activeIds.put(id);
            json.put("version", 2);
            json.put("components", components);
            json.put("active", activeIds);
        } catch (Exception e) {
            Log.e(TAG, "Could not serialize Windows component progress", e);
            return false;
        }

        File parent = file.getParentFile();
        File temporary = new File(parent, file.getName() + ".tmp-" + java.util.UUID.randomUUID());
        if (!FileUtils.writeString(temporary, json.toString())) {
            FileUtils.delete(temporary);
            Log.e(TAG, "Could not write Windows component progress");
            return false;
        }
        try {
            try {
                java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception e) {
            FileUtils.delete(temporary);
            Log.e(TAG, "Could not commit Windows component progress file " + file.getAbsolutePath(), e);
            return false;
        }
    }

    public interface RestoreOriginal { boolean restore(String... dlls); }

    /** Wine's audio driver in the registry: "alsa" or PulseAudio ("pulseaudio" / "pulse-audio-gn"). */
    public static void applyAudioDriver(ImageFs imageFs, String audioDriver) {
        File userRegFile = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");
        try (WineRegistryEditor reg = new WineRegistryEditor(userRegFile)) {
            if (audioDriver.equals("alsa")) reg.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
            else if (audioDriver.equals("pulseaudio") || audioDriver.equals("pulse-audio-gn"))
                reg.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
        }
    }
}
