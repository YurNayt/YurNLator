package com.winlator.cmod.container;

import com.winlator.cmod.core.FileUtils;

import org.json.JSONObject;

import java.io.File;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Locale;
import java.util.UUID;

/** Small filesystem/configuration operations shared by container duplication and removal. */
public final class ContainerFileOps {
    private ContainerFileOps() {}

    public interface DeleteOperation {
        boolean delete(File target);
    }

    public static String uniqueCopyName(String sourceName, String copyLabel, Collection<String> existingNames) {
        String base = sourceName + " (" + copyLabel + ")";
        String candidate = base;
        int number = 2;
        while (containsIgnoreCase(existingNames, candidate)) candidate = base + " " + number++;
        return candidate;
    }

    private static boolean containsIgnoreCase(Collection<String> values, String expected) {
        if (values == null) return false;
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).equals(expected.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    public static JSONObject prepareCopyConfig(JSONObject source, int newId, String newName) throws org.json.JSONException {
        if (source == null || newId <= 0 || newName == null || newName.trim().isEmpty()) {
            throw new org.json.JSONException("Invalid container copy identity");
        }
        JSONObject copy = new JSONObject(source.toString());
        copy.put("id", newId);
        copy.put("name", newName);
        // Pre-setting legacy container files used the model default implicitly.
        if (!copy.has("emulator")) copy.put("emulator", Container.DEFAULT_EMULATOR);
        else if (!(copy.opt("emulator") instanceof String) || copy.optString("emulator").trim().isEmpty()) {
            throw new org.json.JSONException("Invalid emulator setting");
        }
        return copy;
    }

    public static boolean writeJsonAtomically(File target, String json) {
        if (target == null || target.getParentFile() == null || json == null) return false;
        File temporary = new File(target.getParentFile(), ".container-config-" + UUID.randomUUID() + ".tmp");
        try {
            if (!FileUtils.writeString(temporary, json)) return false;
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return target.isFile() && target.length() > 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    public static boolean hasIdentity(File configFile, int id, String expectedName, boolean requireEmulator) {
        try {
            if (configFile == null || !configFile.isFile() || configFile.length() == 0) return false;
            JSONObject saved = new JSONObject(FileUtils.readString(configFile));
            if (saved.getInt("id") != id || !expectedName.equals(saved.getString("name"))) return false;
            if (!requireEmulator) return true;
            return saved.opt("emulator") instanceof String && !saved.optString("emulator").trim().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean preservesSettings(JSONObject source, JSONObject saved) {
        if (source == null || saved == null) return false;
        java.util.Iterator<String> keys = source.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if ("id".equals(key) || "name".equals(key)) continue;
            if (!saved.has(key)) return false;
            Object before = source.opt(key);
            Object after = saved.opt(key);
            if (before == null ? after != null : !before.toString().equals(after != null ? after.toString() : null)) return false;
        }
        return true;
    }

    public static boolean publishCopiedDirectory(File temporaryDirectory, File finalDirectory) {
        File config = temporaryDirectory != null ? new File(temporaryDirectory, ".container") : null;
        if (temporaryDirectory == null || finalDirectory == null || !temporaryDirectory.isDirectory()
                || config == null || !config.isFile() || config.length() == 0 || finalDirectory.exists()) return false;
        try {
            try {
                Files.move(temporaryDirectory.toPath(), finalDirectory.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryDirectory.toPath(), finalDirectory.toPath());
            }
            return finalDirectory.isDirectory() && !temporaryDirectory.exists();
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean deleteAndVerify(File target, DeleteOperation operation) {
        if (target == null || operation == null) return false;
        if (!target.exists() && !FileUtils.isSymlink(target)) return false;
        return operation.delete(target) && !target.exists() && !FileUtils.isSymlink(target);
    }
}
