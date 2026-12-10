package com.winlator.cmod.container;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.util.Log;

import com.winlator.cmod.store.ShortcutArtwork;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Container-relative files with a separate directory for each shortcut record. */
public final class ShortcutAssets {
    public static final String COVER = "cover.png";
    public static final String CACHED_COVER = "cover-auto.img";
    public static final String USER_ICON = "icon-user.png";
    public static final String AUTO_ICON = "icon-auto.png";
    static final List<String> ICON_KINDS = java.util.Arrays.asList(USER_ICON, AUTO_ICON);
    private static final Pattern RECORD_ID = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private ShortcutAssets() {}

    public static File file(Shortcut shortcut, String kind) {
        if (!RECORD_ID.matcher(shortcut.getRecordId()).matches()) return null;
        try {
            return checkedFile(shortcut.container, shortcut.getRecordId(), kind);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static File checkedFile(Container container, String id, String kind) throws IOException {
        File candidate = file(container.getRootDir().getCanonicalFile(), id, kind);
        if (!candidate.equals(candidate.getCanonicalFile())) throw new IOException("Linked shortcut artwork path");
        return candidate;
    }

    static File file(File root, String id, String kind) {
        return new File(root, "app_data/shortcut-artwork/" + id + "/" + kind);
    }

    public static void saveUserIcon(Shortcut shortcut, InputStream input) throws IOException {
        File destination = file(shortcut, USER_ICON);
        if (destination == null || input == null) throw new IOException("Missing shortcut record or icon");
        Files.createDirectories(destination.getParentFile().toPath());
        File temporary = File.createTempFile("icon-", ".png", destination.getParentFile());
        try {
            Files.copy(input, temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (android.graphics.BitmapFactory.decodeFile(temporary.getPath()) == null) {
                throw new IOException("Unreadable shortcut icon");
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    /** The old files are left in place as backups. Claims prevent later reuse of a legacy name. */
    static void migrate(Context context, List<Shortcut> shortcuts) {
        SharedPreferences claims = context.getSharedPreferences("shortcut_asset_migration", Context.MODE_PRIVATE);
        File oldIcons = new File(Environment.getExternalStorageDirectory(), "YurNLator/icons");
        Map<String, Integer> names = new HashMap<>();
        for (Shortcut shortcut : shortcuts) {
            if (!"1".equals(shortcut.getExtra(Shortcut.CREATED_AS_COPY))) {
                names.merge(shortcut.name.toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
        }

        for (Shortcut shortcut : shortcuts) {
            if (shortcut.libraryRecordLocation() == null || file(shortcut, COVER) == null) continue;
            if ("1".equals(shortcut.getExtra(Shortcut.CREATED_AS_COPY))) continue;
            try {
                File oldCoverDirectory = new File(shortcut.container.getRootDir().getCanonicalFile(), "app_data/cover_arts");
                String oldCoverName = UUID.nameUUIDFromBytes(shortcut.getRecordId().getBytes(StandardCharsets.UTF_8)) + ".png";
                File oldCover = new File(oldCoverDirectory, oldCoverName);
                String oldCoverPath = shortcut.getExtra("customCoverArtPath");
                if (!oldCoverPath.isEmpty() && oldCover.isFile() && oldCover.equals(oldCover.getCanonicalFile())
                        && new File(oldCoverPath).getCanonicalFile().equals(oldCover)) {
                    migrateFile(claims, "cover:" + shortcut.getRecordId(), shortcut, oldCover, COVER, true);
                }
                String legacyName = shortcut.name.toLowerCase(Locale.ROOT);
                boolean unique = names.get(legacyName) == 1;
                migrateFile(claims, "icon:user:" + legacyName, shortcut,
                        new File(oldIcons, shortcut.name + ".user.png"), USER_ICON, unique);
                migrateFile(claims, "icon:auto:" + legacyName, shortcut,
                        new File(oldIcons, shortcut.name + ".png"), AUTO_ICON, unique);
                shortcut.refreshRecordIcon();
            } catch (IOException | SecurityException error) {
                Log.w("ShortcutAssets", "Could not migrate artwork for " + shortcut.file, error);
            }
        }
    }

    private static void migrateFile(SharedPreferences prefs, String key, Shortcut shortcut,
                                    File source, String kind, boolean unique) throws IOException {
        if (!source.isFile() || Files.isSymbolicLink(source.toPath())) return;
        if (prefs.getBoolean(key + ":done", false)) return;
        String owner = prefs.getString(key, null);
        if (!unique) {
            if (owner == null) prefs.edit().putString(key, "ambiguous").commit();
            return;
        }
        String recordId = shortcut.getRecordId();
        if (owner != null && !owner.equals(recordId)) return;
        if (owner == null && !prefs.edit().putString(key, recordId).commit()) return;
        File target = file(shortcut, kind);
        if (!target.exists()) copy(source, target);
        prefs.edit().putBoolean(key + ":done", true).commit();
    }

    static void copyForClone(Shortcut source, Container target, String id, List<File> copied) throws IOException {
        for (String kind : ICON_KINDS) {
            File icon = file(source, kind);
            if (kind.equals(AUTO_ICON) && (icon == null || !icon.isFile())) icon = source.iconFile;
            copyForClone(icon, target, id, kind, copied);
        }
        String cover = source.getCustomCoverArtPath();
        if (cover != null) {
            copyForClone(new File(cover), target, id, COVER, copied);
        } else if (source.container.getManager() != null) {
            File cached = ShortcutArtwork.coverForClone(source.container.getManager().getContext(), source);
            copyForClone(cached, target, id, CACHED_COVER, copied);
        }
    }

    private static void copyForClone(File source, Container target, String id, String kind, List<File> copied)
            throws IOException {
        if (source == null || !source.isFile()) return;
        File destination = checkedFile(target, id, kind);
        copy(source, destination);
        copied.add(destination);
    }

    private static void copy(File source, File destination) throws IOException {
        if (Files.isSymbolicLink(source.toPath())) throw new IOException("Artwork is a symbolic link");
        Files.createDirectories(destination.getParentFile().toPath());
        File pending = File.createTempFile("artwork-", ".tmp", destination.getParentFile());
        try {
            Files.copy(source.toPath(), pending.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.move(pending.toPath(), destination.toPath());
        } finally {
            Files.deleteIfExists(pending.toPath());
        }
    }
}
