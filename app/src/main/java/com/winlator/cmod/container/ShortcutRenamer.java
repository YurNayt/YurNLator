package com.winlator.cmod.container;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.util.Log;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;

/** Shared, rollback-safe rename operation for shortcut editors. */
public final class ShortcutRenamer {
    private static final String TAG = "ShortcutRenamer";

    public enum Status { RENAMED, UNCHANGED, NAME_TAKEN, INVALID_NAME, FAILED }

    public static final class Result {
        public final Status status;
        public final Shortcut shortcut;

        private Result(Status status, Shortcut shortcut) {
            this.status = status;
            this.shortcut = shortcut;
        }

        public boolean succeeded() { return status == Status.RENAMED || status == Status.UNCHANGED; }
    }

    private ShortcutRenamer() {}

    public static Result rename(Context context, Shortcut shortcut, String requestedName) {
        if (shortcut == null || shortcut.file == null || requestedName == null)
            return new Result(Status.INVALID_NAME, shortcut);

        String name = requestedName.trim().replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceAll("[\\p{Cntrl}]", " ").trim();
        if (name.isEmpty() || name.equals(".") || name.equals(".."))
            return new Result(Status.INVALID_NAME, shortcut);
        // The desktop file name and its actual Name= value are independent. Only the
        // latter determines whether the requested display name is already saved.
        if (name.equals(shortcut.desktopName))
            return new Result(Status.UNCHANGED, shortcut);

        File source = shortcut.file;
        File parent = source.getParentFile();
        if (parent == null || !source.isFile() || !source.getName().endsWith(".desktop"))
            return new Result(Status.FAILED, shortcut);
        File target = new File(parent, name + ".desktop");
        boolean sameTarget = target.equals(source);
        if (!sameTarget && target.exists()) return new Result(Status.NAME_TAKEN, shortcut);

        String oldBase = source.getName().substring(0, source.getName().length() - ".desktop".length());
        File oldLink = new File(parent, oldBase + ".lnk");
        File targetLink = new File(parent, name + ".lnk");
        boolean hasLink = oldLink.isFile();
        if (!sameTarget && hasLink && targetLink.exists()) return new Result(Status.NAME_TAKEN, shortcut);

        File staged = new File(parent, ".shortcut-rename-" + UUID.randomUUID() + ".tmp");
        File backup = new File(parent, ".shortcut-rename-" + UUID.randomUUID() + ".bak");
        File backupLink = new File(parent, ".shortcut-link-rename-" + UUID.randomUUID() + ".bak");
        boolean sourceBackedUp = false;
        boolean targetCreated = false;
        boolean linkBackedUp = false;
        boolean targetLinkCreated = false;
        try {
            byte[] original = Files.readAllBytes(source.toPath());
            byte[] updated = updateDesktopName(original, name);
            if (updated == null) return new Result(Status.FAILED, shortcut);
            updated = setUserRenamedFlag(updated);

            try (FileOutputStream output = new FileOutputStream(staged)) {
                output.write(updated);
                output.getFD().sync();
            }

            // All moves stay in the same directory/filesystem. Files.move without REPLACE_EXISTING
            // also protects against a target created after the initial collision check.
            Files.move(source.toPath(), backup.toPath());
            sourceBackedUp = true;
            Files.move(staged.toPath(), target.toPath());
            targetCreated = true;
            if (hasLink && !sameTarget) {
                Files.move(oldLink.toPath(), backupLink.toPath());
                linkBackedUp = true;
                Files.move(backupLink.toPath(), targetLink.toPath());
                linkBackedUp = false;
                targetLinkCreated = true;
            }

            Shortcut renamed = new Shortcut(shortcut.container, target);
            if (!shortcut.getRecordId().equals(renamed.getRecordId())
                    || !name.equals(renamed.desktopName)
                    || !"true".equals(renamed.getExtra("userRenamed"))) {
                if (targetLinkCreated) {
                    Files.move(targetLink.toPath(), oldLink.toPath());
                    targetLinkCreated = false;
                }
                Files.move(target.toPath(), staged.toPath());
                targetCreated = false;
                Files.move(backup.toPath(), source.toPath());
                sourceBackedUp = false;
                return new Result(Status.FAILED, shortcut);
            }

            if (!sameTarget) updatePinnedPath(context, shortcut, target);
            if (!backup.delete()) Log.w(TAG, "Could not remove rename backup: " + backup);
            return new Result(Status.RENAMED, renamed);
        } catch (Exception e) {
            Log.e(TAG, "Shortcut rename failed", e);
            if (sourceBackedUp) {
                try {
                    if (targetLinkCreated && targetLink.exists()) Files.move(targetLink.toPath(), oldLink.toPath());
                    else if (linkBackedUp && backupLink.exists() && !oldLink.exists()) Files.move(backupLink.toPath(), oldLink.toPath());
                    if (targetCreated && target.exists() && !staged.exists()) Files.move(target.toPath(), staged.toPath());
                    if (!source.exists()) Files.move(backup.toPath(), source.toPath());
                } catch (Exception rollbackError) {
                    Log.e(TAG, "Could not fully roll back shortcut rename; original remains in backup files", rollbackError);
                }
            }
            return new Result(Status.FAILED, shortcut);
        } finally {
            if (staged.exists() && !staged.delete()) Log.w(TAG, "Could not remove rename temp: " + staged);
            if (!sourceBackedUp && backup.exists() && !backup.delete()) Log.w(TAG, "Could not remove rename backup: " + backup);
            if (!linkBackedUp && backupLink.exists() && !backupLink.delete()) Log.w(TAG, "Could not remove link rename backup: " + backupLink);
        }
    }

    private static void updatePinnedPath(Context context, Shortcut shortcut, File target) throws IOException {
        String uuid = shortcut.getExtra("uuid");
        if (uuid == null || uuid.isEmpty()) return;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return;

        for (ShortcutInfo pinned : manager.getPinnedShortcuts()) {
            if (!uuid.equals(pinned.getId())) continue;
            Intent[] intents = pinned.getIntents();
            if (intents == null || intents.length == 0) continue;
            int last = intents.length - 1;
            Intent launch = intents[last];
            if (launch == null || launch.getIntExtra("container_id", Integer.MIN_VALUE) != shortcut.container.id) continue;
            String oldPath = launch.getStringExtra("shortcut_path");
            if (oldPath == null || !new File(oldPath).getCanonicalFile().equals(shortcut.file.getCanonicalFile())) continue;

            intents[last] = new Intent(launch).putExtra("shortcut_path", target.getPath());
            ShortcutInfo update = new ShortcutInfo.Builder(context, uuid).setIntents(intents).build();
            // Keep the original .desktop path if Android rejects the matching pin's update.
            if (!manager.updateShortcuts(Collections.singletonList(update))) {
                throw new IOException("Android rejected the pinned shortcut path update");
            }
            return;
        }
    }

    /** Replaces only Name entries in [Desktop Entry], preserving all other bytes and line endings. */
    private static byte[] updateDesktopName(byte[] bytes, String name) {
        byte[] replacement = name.getBytes(StandardCharsets.UTF_8);
        byte[] lf = new byte[] {'\n'};
        byte[] crlf = new byte[] {'\r', '\n'};
        byte[] lineEnding = indexOf(bytes, crlf) >= 0 ? crlf : lf;
        String section = "";
        boolean desktopSectionFound = false;
        boolean nameFound = false;
        ByteArrayOutputStream output = new ByteArrayOutputStream(bytes.length + replacement.length + lineEnding.length);
        int start = 0;
        while (start < bytes.length) {
            int lineEnd = start;
            while (lineEnd < bytes.length && bytes[lineEnd] != '\n' && bytes[lineEnd] != '\r') lineEnd++;
            int end = lineEnd;
            if (end < bytes.length && bytes[end] == '\r') end++;
            if (end < bytes.length && bytes[end] == '\n') end++;

            String line = new String(bytes, start, lineEnd - start, StandardCharsets.UTF_8);
            String trimmed = line.trim();
            String header = trimmed.replace("\uFEFF", "");
            if (header.startsWith("[") && header.endsWith("]")) {
                if (section.equals("Desktop Entry") && !nameFound) {
                    appendName(output, replacement, lineEnding);
                    nameFound = true;
                }
                section = header.substring(1, header.length() - 1);
                if (section.equals("Desktop Entry")) desktopSectionFound = true;
            } else if (section.equals("Desktop Entry")) {
                int first = start;
                while (first < lineEnd && (bytes[first] == ' ' || bytes[first] == '\t')) first++;
                if (startsWith(bytes, first, lineEnd, "Name=")) {
                    output.write(bytes, start, first - start);
                    writeAscii(output, "Name=");
                    output.write(replacement, 0, replacement.length);
                    nameFound = true;
                    output.write(bytes, lineEnd, end - lineEnd);
                } else output.write(bytes, start, end - start);
                start = end;
                continue;
            }
            output.write(bytes, start, end - start);
            start = end;
        }
        if (!desktopSectionFound) return null;
        if (!nameFound) {
            byte[] written = output.toByteArray();
            if (written.length > 0 && written[written.length - 1] != '\n' && written[written.length - 1] != '\r') output.write(lineEnding, 0, lineEnding.length);
            appendName(output, replacement, lineEnding);
        }
        return output.toByteArray();
    }

    /** Adds or updates userRenamed only in [Extra Data], preserving every other line. */
    private static byte[] setUserRenamedFlag(byte[] bytes) {
        byte[] lf = new byte[] {'\n'};
        byte[] crlf = new byte[] {'\r', '\n'};
        byte[] lineEnding = indexOf(bytes, crlf) >= 0 ? crlf : lf;
        String section = "";
        boolean extraDataFound = false;
        boolean flagWritten = false;
        ByteArrayOutputStream output = new ByteArrayOutputStream(bytes.length + 32);
        int start = 0;
        while (start < bytes.length) {
            int lineEnd = start;
            while (lineEnd < bytes.length && bytes[lineEnd] != '\n' && bytes[lineEnd] != '\r') lineEnd++;
            int end = lineEnd;
            if (end < bytes.length && bytes[end] == '\r') end++;
            if (end < bytes.length && bytes[end] == '\n') end++;

            String line = new String(bytes, start, lineEnd - start, StandardCharsets.UTF_8);
            String header = line.trim().replace("\uFEFF", "");
            if (header.startsWith("[") && header.endsWith("]")) {
                if (section.equals("Extra Data") && !flagWritten) {
                    appendExtraFlag(output, lineEnding);
                    flagWritten = true;
                }
                section = header.substring(1, header.length() - 1);
                if (section.equals("Extra Data")) extraDataFound = true;
                output.write(bytes, start, end - start);
            } else if (section.equals("Extra Data")) {
                int first = start;
                while (first < lineEnd && (bytes[first] == ' ' || bytes[first] == '\t')) first++;
                if (startsWith(bytes, first, lineEnd, "userRenamed=")) {
                    output.write(bytes, start, first - start);
                    writeAscii(output, "userRenamed=true");
                    output.write(bytes, lineEnd, end - lineEnd);
                    flagWritten = true;
                } else output.write(bytes, start, end - start);
            } else output.write(bytes, start, end - start);
            start = end;
        }

        if (extraDataFound && !flagWritten) {
            if (output.size() > 0) {
                byte[] written = output.toByteArray();
                if (written[written.length - 1] != '\n' && written[written.length - 1] != '\r') {
                    output.write(lineEnding, 0, lineEnding.length);
                }
            }
            appendExtraFlag(output, lineEnding);
        } else if (!extraDataFound) {
            if (output.size() > 0) {
                byte[] written = output.toByteArray();
                if (written[written.length - 1] != '\n' && written[written.length - 1] != '\r') {
                    output.write(lineEnding, 0, lineEnding.length);
                }
            }
            writeAscii(output, "[Extra Data]");
            output.write(lineEnding, 0, lineEnding.length);
            appendExtraFlag(output, lineEnding);
        }
        return output.toByteArray();
    }

    private static void appendExtraFlag(ByteArrayOutputStream output, byte[] lineEnding) {
        writeAscii(output, "userRenamed=true");
        output.write(lineEnding, 0, lineEnding.length);
    }

    private static void appendName(ByteArrayOutputStream output, byte[] name, byte[] lineEnding) {
        writeAscii(output, "Name=");
        output.write(name, 0, name.length);
        output.write(lineEnding, 0, lineEnding.length);
    }

    private static void writeAscii(ByteArrayOutputStream output, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        output.write(bytes, 0, bytes.length);
    }

    private static boolean startsWith(byte[] bytes, int start, int end, String value) {
        if (end - start < value.length()) return false;
        for (int i = 0; i < value.length(); i++) if (bytes[start + i] != (byte) value.charAt(i)) return false;
        return true;
    }

    private static int indexOf(byte[] bytes, byte[] value) {
        outer: for (int i = 0; i <= bytes.length - value.length; i++) {
            for (int j = 0; j < value.length; j++) if (bytes[i + j] != value[j]) continue outer;
            return i;
        }
        return -1;
    }
}
