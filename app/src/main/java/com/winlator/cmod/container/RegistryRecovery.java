package com.winlator.cmod.container;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Only replace missing files or clearly broken headers. Never infer damage from a Wine launch failure. */
public final class RegistryRecovery {
    static final List<String> NAMES = Arrays.asList("system.reg", "user.reg", "userdef.reg");

    private RegistryRecovery() {}

    private static String header(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("Linked registry file");
        if (Files.notExists(file.toPath())) return "";
        byte[] bytes = new byte[1024];
        int n = 0;
        try (InputStream input = Files.newInputStream(file.toPath())) {
            while (n < bytes.length) {
                int count = input.read(bytes, n, bytes.length - n);
                if (count < 0) break;
                n += count;
            }
        }
        return new String(bytes, 0, n, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static List<String> damaged(File wine) throws IOException {
        if (!wine.isDirectory() || Files.isSymbolicLink(wine.toPath())) throw new IOException("Invalid prefix");
        List<String> result = new ArrayList<>();
        for (String name : NAMES) {
            String h = header(new File(wine, name));
            if (h.startsWith("WINE REGISTRY Version ") && h.indexOf('\0') < 0) continue;
            result.add(name);
        }
        return result;
    }

    static boolean usable(File source) throws IOException {
        String h = header(source);
        return h.startsWith("WINE REGISTRY Version 2\n") && h.contains("\n#arch=win64\n")
                && h.contains("\n[") && h.indexOf('\0') < 0;
    }

    private static void copy(File src, File dst) throws IOException {
        Files.createFile(dst.toPath());
        try (FileOutputStream stream = new FileOutputStream(dst)) {
            Files.copy(src.toPath(), stream);
            stream.getFD().sync();
        }
    }

    interface Commit { boolean save(); }

    static void restore(File wine, File stage, List<String> confirmed, Commit commit) throws IOException {
        if (confirmed.isEmpty() || !damaged(wine).equals(confirmed)) throw new IOException("Registry changed");
        for (String name : confirmed) {
            if (!usable(new File(stage, name))) throw new IOException("Invalid replacement for " + name);
        }
        File backup = Files.createTempDirectory(wine.toPath(), ".registry-backup-").toFile();
        for (String name : confirmed) {
            File original = new File(wine, name);
            if (original.exists()) copy(original, new File(backup, name));
        }
        List<String> moved = new ArrayList<>();
        try {
            for (String name : confirmed) {
                File target = new File(wine, name);
                File next = new File(stage, name + ".ready");
                copy(new File(stage, name), next);
                Files.move(next.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                moved.add(name);
            }
            // Let Wine and the component installer reapply their registry entries at the next boot.
            for (String marker : Arrays.asList(".update-timestamp", ".wincomponents-progress.json")) {
                File file = new File(wine, marker);
                if (file.isFile() && !Files.isSymbolicLink(file.toPath())) {
                    Files.move(file.toPath(), new File(backup, marker).toPath());
                    moved.add(marker);
                }
            }
            if (!commit.save()) throw new IOException("Unable to save prefix state");
        } catch (IOException | RuntimeException failure) {
            for (String name : moved) {
                File old = new File(backup, name);
                File target = new File(wine, name);
                try {
                    if (old.isFile()) {
                        File rollback = new File(stage, name + ".rollback");
                        copy(old, rollback);
                        Files.move(rollback.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } else Files.delete(target.toPath());
                } catch (IOException e) {
                    failure.addSuppressed(e);
                }
            }
            throw failure;
        }
    }
}
