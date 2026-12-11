package com.winlator.cmod.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Searches by name within a chosen directory without following directory links. */
public final class FileManagerSearch {
    private FileManagerSearch() {}

    public static List<File> find(File directory, String query, int limit) throws IOException {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        Set<File> matches = new LinkedHashSet<>();
        if (needle.isEmpty() || limit <= 0) return new ArrayList<>();
        Path root = directory.getCanonicalFile().toPath();
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            private FileVisitResult match(Path path) {
                if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE;
                if (!path.equals(root) && path.getFileName().toString().toLowerCase(Locale.ROOT).contains(needle)) {
                    matches.add(path.toFile());
                }
                return matches.size() >= limit ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return match(dir);
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                return attrs.isRegularFile() ? match(file)
                        : Thread.currentThread().isInterrupted() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException error) throws IOException {
                if (file.equals(root)) throw error;
                return Thread.currentThread().isInterrupted() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }
        });
        return new ArrayList<>(matches);
    }
}
