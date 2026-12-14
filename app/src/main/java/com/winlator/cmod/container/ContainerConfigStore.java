package com.winlator.cmod.container;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

final class ContainerConfigStore {
    private ContainerConfigStore() {}

    static File backup(File config) {
        return new File(config.getParentFile(), ".container.bak");
    }

    // Only backups written for this directory are candidates for recovery.
    static JSONObject readBackup(File config, int id) {
        File copy = backup(config);
        try {
            if (!copy.isFile() || Files.isSymbolicLink(copy.toPath())) return null;
            JSONObject data = new JSONObject(new String(Files.readAllBytes(copy.toPath()), StandardCharsets.UTF_8));
            if (data.getInt("id") != id) return null;
            for (String key : new String[]{"name", "screenSize", "wineVersion"}) {
                if (!(data.opt(key) instanceof String) || data.getString(key).trim().isEmpty()) return null;
            }
            return data;
        } catch (Exception ignored) {
            return null;
        }
    }

    static synchronized boolean save(File config, String json) {
        if (json == null || json.isEmpty() || config.getParentFile() == null) return false;
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        try {
            replace(config, bytes);
        } catch (IOException | SecurityException e) {
            return false;
        }
        // Never fail a committed update merely because its redundant copy could not be refreshed.
        try {
            replace(backup(config), bytes);
        } catch (IOException | SecurityException ignored) {}
        return true;
    }

    // Called only after explicit confirmation and a second check that the primary is invalid.
    static void preserveDamaged(File config) throws IOException {
        if (Files.notExists(config.toPath())) return;
        if (!config.isFile() || Files.isSymbolicLink(config.toPath())) throw new IOException("Invalid config path");
        File snapshot = File.createTempFile(".container.damaged-", ".json", config.getParentFile());
        try (FileOutputStream stream = new FileOutputStream(snapshot)) {
            Files.copy(config.toPath(), stream);
            stream.getFD().sync();
        }
        syncDirectory(config.getParentFile());
    }

    private static void replace(File target, byte[] bytes) throws IOException {
        File dir = target.getParentFile();
        File tmp = File.createTempFile(".container-config-", ".tmp", dir);
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory(dir);
        } finally {
            tmp.delete();
        }
    }

    private static void syncDirectory(File dir) {
        try (FileChannel channel = FileChannel.open(dir.toPath(), StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // Some Android filesystems do not allow opening directories as channels.
        }
    }
}
