package com.winlator.cmod.container;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

public class Shortcut {
    public static final String WINE_VERSION = "wineVersion";
    public static final String RECORD_ID = "recordId";
    public final Container container;
    public final String name;
    public final String desktopName;
    public final String path;
    public Bitmap icon;
    public final File file;
    public File iconFile;
    public final String wmClass;
    private final JSONObject extraData = new JSONObject();
    private Bitmap coverArt;
    private String customCoverArtPath;
    private String temporaryLibraryId;

    private static final String COVER_ART_DIR = "app_data/cover_arts/";

    public Shortcut(Container container, File file) {
        this.container = container;
        this.file = file;

        String execArgs = "";
        String desktopName = "";
        Bitmap icon = null;
        File iconFile = null;
        String wmClass = "";

        File[] iconDirs = {container.getIconsDir(64), container.getIconsDir(48), container.getIconsDir(32), container.getIconsDir(16)};
        String section = "";

        int index;
        for (String line : FileUtils.readLines(file)) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                section = line.substring(1, line.indexOf("]"));
            }
            else {
                index = line.indexOf("=");
                if (index == -1) continue;
                String key = line.substring(0, index);
                String value = line.substring(index+1);

                if (section.equals("Desktop Entry")) {
                    if (key.equals("Exec")) execArgs = value;
                    if (key.equals("Name")) desktopName = value;
                    if (key.equals("Icon")) {
                        for (File iconDir : iconDirs) {
                            File potentialIcon = new File(iconDir, value+".png");
                            if (!potentialIcon.exists()) potentialIcon = new File(iconDir, value+".ico");

                            if (potentialIcon.isFile()){
                                icon = BitmapFactory.decodeFile(potentialIcon.getPath());
                                iconFile = potentialIcon;
                                break;
                            }
                        }
                    }
                    if (key.equals("StartupWMClass")) wmClass = value;
                }
                else if (section.equals("Extra Data")) {
                    try {
                        extraData.put(key, value);
                    }
                    catch (JSONException e) {}
                }
            }
        }

        try {
            File externalStorage = Environment.getExternalStorageDirectory();
            File customIconsDir = new File(externalStorage, "YurNLator/icons");
            String baseName = FileUtils.getBasename(file.getPath());
            File customIcon = new File(customIconsDir, baseName + ".png");

            if (customIcon.exists()) {
                Bitmap customBitmap = BitmapFactory.decodeFile(customIcon.getAbsolutePath());
                if (customBitmap != null) {
                    icon = customBitmap;
                    iconFile = customIcon;
                }
            }
        } catch (Exception e) {}

        this.name = FileUtils.getBasename(file.getPath());
        this.desktopName = desktopName;

        this.icon = icon;
        this.iconFile = iconFile;

        if (execArgs.contains("wine ")) {
            this.path = StringUtils.unescape(StringUtils.repairDroppedSpaces(execArgs.substring(execArgs.lastIndexOf("wine ") + 4)));
        } else {
            this.path = execArgs;
        }

        this.wmClass = wmClass;

        this.customCoverArtPath = getExtra("customCoverArtPath");
        loadCoverArt();
        Container.checkObsoleteOrMissingProperties(extraData);
    }

    private void loadCoverArt() {
        if (customCoverArtPath != null && !customCoverArtPath.isEmpty()) {
            File customCoverArtFile = new File(customCoverArtPath);
            if (customCoverArtFile.isFile()) {
                this.coverArt = BitmapFactory.decodeFile(customCoverArtFile.getPath());
                return;
            }
        }
        File defaultCoverArtFile = new File(COVER_ART_DIR, this.name + ".png");
        if (defaultCoverArtFile.isFile()) {
            this.coverArt = BitmapFactory.decodeFile(defaultCoverArtFile.getPath());
        }
    }

    public Bitmap getCoverArt() { return coverArt; }
    public void setCoverArt(Bitmap coverArt) { this.coverArt = coverArt; }
    public String getCustomCoverArtPath() { return customCoverArtPath; }

    public void setCustomCoverArtPath(String customCoverArtPath) {
        this.customCoverArtPath = customCoverArtPath;
        putExtra("customCoverArtPath", customCoverArtPath);
        saveData();
    }

    public String getExtra(String name) { return getExtra(name, ""); }

    public String getRecordId() {
        return temporaryLibraryId == null ? getExtra(RECORD_ID) : "";
    }

    /** Available to this library snapshot only. Never written to the desktop file. */
    public String getLibraryUiId() {
        return temporaryLibraryId != null ? temporaryLibraryId : getRecordId();
    }

    void markRecordIdUnavailable() {
        if (temporaryLibraryId == null) temporaryLibraryId = "temporary-shortcut:" + UUID.randomUUID();
    }

    /**
     * Persists the library record ID without rewriting or normalizing the rest of the desktop file.
     */
    public boolean setRecordId(String recordId) {
        if (recordId == null || recordId.isEmpty() || !file.getName().endsWith(".desktop")) return false;

        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException | SecurityException e) {
            return false;
        }
        ArrayList<String> updated = new ArrayList<>(lines.size() + 2);
        String section = "";
        boolean recordWritten = false;
        boolean extraSectionFound = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (section.equals("Extra Data") && !recordWritten) {
                    updated.add(RECORD_ID + "=" + recordId);
                    recordWritten = true;
                }
                section = trimmed.substring(1, trimmed.length() - 1);
                if (section.equals("Extra Data")) extraSectionFound = true;
                updated.add(line);
                continue;
            }

            if (section.equals("Extra Data") && trimmed.startsWith(RECORD_ID + "=")) {
                if (!recordWritten) {
                    updated.add(RECORD_ID + "=" + recordId);
                    recordWritten = true;
                }
                continue;
            }
            updated.add(line);
        }

        if (section.equals("Extra Data") && !recordWritten) {
            updated.add(RECORD_ID + "=" + recordId);
            recordWritten = true;
        }
        if (!extraSectionFound) {
            if (!updated.isEmpty() && !updated.get(updated.size() - 1).isEmpty()) updated.add("");
            updated.add("[Extra Data]");
            updated.add(RECORD_ID + "=" + recordId);
        }

        File staged = null;
        try {
            staged = File.createTempFile(".record-id-", ".tmp", file.getAbsoluteFile().getParentFile());
            if (!FileUtils.writeString(staged, String.join("\n", updated) + "\n") || !file.isFile()) return false;
            Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            putExtra(RECORD_ID, recordId);
            temporaryLibraryId = null;
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        } finally {
            if (staged != null && staged.exists()) staged.delete();
        }
    }

    public String getWineVersion() {
        String version = getExtra(WINE_VERSION);
        return version.isEmpty() ? container.getWineVersion() : version;
    }

    public void pinWineVersion() {
        if (getExtra(WINE_VERSION).isEmpty()) {
            putExtra(WINE_VERSION, container.getWineVersion());
            saveData();
        }
    }

    public String getExtra(String name, String fallback) {
        try { return extraData.has(name) ? extraData.getString(name) : fallback; }
        catch (JSONException e) { return fallback; }
    }

    public void putExtra(String name, String value) {
        try {
            if (value != null) {
                extraData.put(name, value);
            }
            else extraData.remove(name);

        }
        catch (JSONException e) {}
    }

    public void saveData() {
        if (!file.getName().endsWith(".desktop")) return;

        ArrayList<String> lines = FileUtils.readLines(file);
        ArrayList<String> updated = new ArrayList<>(lines.size() + extraData.length() + 2);
        String section = "";
        java.util.HashSet<String> writtenKeys = new java.util.HashSet<>();
        boolean extraSectionFound = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (section.equals("Extra Data")) appendMissingExtraData(updated, writtenKeys);
                section = trimmed.substring(1, trimmed.length() - 1);
                if (section.equals("Extra Data")) extraSectionFound = true;
                updated.add(line);
                continue;
            }

            if (section.equals("Extra Data")) {
                int separator = line.indexOf('=');
                if (separator > 0) {
                    String key = line.substring(0, separator).trim();
                    if (extraData.has(key)) {
                        if (writtenKeys.add(key)) {
                            try {
                                updated.add(key + "=" + extraData.getString(key));
                            } catch (JSONException e) {
                                updated.add(line);
                            }
                        }
                        continue;
                    }
                    continue;
                }
            }
            updated.add(line);
        }

        if (section.equals("Extra Data")) appendMissingExtraData(updated, writtenKeys);
        else if (!extraSectionFound && extraData.length() > 0) {
            if (!updated.isEmpty() && !updated.get(updated.size() - 1).isEmpty()) updated.add("");
            updated.add("[Extra Data]");
            appendMissingExtraData(updated, writtenKeys);
        }

        FileUtils.writeString(file, String.join("\n", updated) + "\n");
    }

    private void appendMissingExtraData(ArrayList<String> lines, java.util.Set<String> writtenKeys) {
        Iterator<String> keys = extraData.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!writtenKeys.add(key)) continue;
            try {
                lines.add(key + "=" + extraData.getString(key));
            } catch (JSONException ignored) {}
        }
    }

    /**
     * Removes the shortcut for good: its .desktop and the Windows .lnk / .bat next to it (any
     * letter case). A .lnk left behind made the library create the .desktop again on the next
     * load, so the game came back after "Remove". True when nothing of it is left.
     */
    public boolean remove() {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        File dir = file.getParentFile();
        File[] siblings = dir != null ? dir.listFiles() : null;
        if (siblings != null) for (File f : siblings) {
            String n = f.getName();
            int d = n.lastIndexOf('.');
            if (d <= 0 || !n.substring(0, d).equalsIgnoreCase(base)) continue;
            String ext = n.substring(d + 1).toLowerCase(java.util.Locale.ROOT);
            if (ext.equals("lnk") || ext.equals("bat") || ext.equals("desktop")) f.delete();
        }
        file.delete();
        if (siblings == null) return !file.exists();
        for (File f : siblings) if (f.exists()) {
            String n = f.getName();
            int d = n.lastIndexOf('.');
            if (d > 0 && n.substring(0, d).equalsIgnoreCase(base)
                    && (n.toLowerCase(java.util.Locale.ROOT).endsWith(".lnk") || n.toLowerCase(java.util.Locale.ROOT).endsWith(".desktop"))) return false;
        }
        return !file.exists();
    }

    public void genUUID() {
        if (getExtra("uuid").equals("")) {
            putExtra("uuid", UUID.randomUUID().toString());
            saveData();
        }
    }

    public boolean saveCustomCoverArt(Bitmap coverArt) {
        File coverArtDir = new File(container.getRootDir(), COVER_ART_DIR);
        if (!coverArtDir.isDirectory() && !coverArtDir.mkdirs()) return false;
        String id = getRecordId().isEmpty() ? file.getPath() : getRecordId();
        String key = UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        File coverFile = new File(coverArtDir, key + ".png");
        File pending = null;
        try {
            pending = File.createTempFile("cover-", ".png", coverArtDir);
            if (!FileUtils.saveBitmapToFile(coverArt, pending) || pending.length() == 0 || !pending.renameTo(coverFile)) {
                return false;
            }
            this.coverArt = coverArt;
            setCustomCoverArtPath(coverFile.getPath());
            return true;
        } catch (IOException e) {
            Log.e("Shortcut", "Could not save cover art", e);
            return false;
        } finally {
            if (pending != null) pending.delete();
        }
    }

    public void removeCustomCoverArt() {
        if (customCoverArtPath != null && !customCoverArtPath.isEmpty()) {
            File customCoverArtFile = new File(customCoverArtPath);
            if (customCoverArtFile.exists()) customCoverArtFile.delete();
        }

        this.customCoverArtPath = null;
        this.coverArt = null;
        putExtra("customCoverArtPath", null);
        saveData();
    }

    public boolean cloneToContainer(Container newContainer) {
        File temporaryFile = null;
        try {
            if (newContainer == null || this.container == null || this.file == null
                    || newContainer.id == this.container.id) return false;
            File newShortcutFile = new File(newContainer.getDesktopDir(), this.file.getName());
            if (this.file.getCanonicalFile().equals(newShortcutFile.getCanonicalFile())
                    || newShortcutFile.exists()) return false;
            File targetDirectory = newShortcutFile.getParentFile();
            if (targetDirectory == null || !targetDirectory.isDirectory()) return false;

            ArrayList<String> lines = FileUtils.readLines(this.file);
            StringBuilder updatedContent = new StringBuilder();
            boolean containerIdFound = false;
            boolean extraDataFound = false;
            boolean extraDataFinalized = false;
            boolean recordIdWritten = false;
            boolean uuidWritten = false;
            boolean wineVersionWritten = false;
            String newRecordId;
            do {
                newRecordId = UUID.randomUUID().toString();
            } while (newRecordId.equalsIgnoreCase(getRecordId())
                    || newRecordId.equalsIgnoreCase(getExtra("uuid")));
            String newUuid;
            do {
                newUuid = UUID.randomUUID().toString();
            } while (newUuid.equalsIgnoreCase(newRecordId)
                    || newUuid.equalsIgnoreCase(getRecordId())
                    || newUuid.equalsIgnoreCase(getExtra("uuid")));

            String section = "";
            int lastExtraDataSectionIndex = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).trim().equals("[Extra Data]")) lastExtraDataSectionIndex = i;
            }
            int currentExtraDataSectionIndex = -1;

            for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                String line = lines.get(lineIndex);
                String trimmed = line.trim();
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    if (section.equals("Extra Data") && !extraDataFinalized) {
                        if (!recordIdWritten) {
                            updatedContent.append(RECORD_ID).append('=').append(newRecordId).append('\n');
                            recordIdWritten = true;
                        }
                        if (!uuidWritten) {
                            updatedContent.append("uuid=").append(newUuid).append('\n');
                            uuidWritten = true;
                        }
                        if (currentExtraDataSectionIndex == lastExtraDataSectionIndex && !wineVersionWritten) {
                            updatedContent.append(WINE_VERSION).append('=').append(container.getWineVersion()).append('\n');
                            wineVersionWritten = true;
                        }
                        extraDataFinalized = true;
                    }
                    section = trimmed.substring(1, trimmed.length() - 1);
                    if (section.equals("Extra Data")) {
                        extraDataFound = true;
                        extraDataFinalized = false;
                        currentExtraDataSectionIndex = lineIndex;
                    }
                    updatedContent.append(line).append('\n');
                    continue;
                }

                if (line.startsWith("container_id:")) {
                    updatedContent.append("container_id:").append(newContainer.id).append("\n");
                    containerIdFound = true;
                } else if (section.equals("Extra Data")) {
                    int separator = line.indexOf('=');
                    String key = separator > 0 ? line.substring(0, separator).trim() : "";
                    if (key.equals(RECORD_ID)) {
                        if (!recordIdWritten) {
                            updatedContent.append(RECORD_ID).append('=').append(newRecordId).append('\n');
                            recordIdWritten = true;
                        }
                    } else if (key.equals("uuid")) {
                        if (!uuidWritten) {
                            updatedContent.append("uuid=").append(newUuid).append('\n');
                            uuidWritten = true;
                        }
                    } else if (key.equals(WINE_VERSION)) {
                        String value = line.substring(separator + 1);
                        if (!wineVersionWritten && !value.trim().isEmpty()) {
                            updatedContent.append(line).append('\n');
                            wineVersionWritten = true;
                        }
                    } else {
                        updatedContent.append(line).append('\n');
                    }
                } else {
                    updatedContent.append(line).append("\n");
                }
            }

            if (section.equals("Extra Data") && !extraDataFinalized) {
                if (!recordIdWritten) {
                    updatedContent.append(RECORD_ID).append('=').append(newRecordId).append('\n');
                    recordIdWritten = true;
                }
                if (!uuidWritten) {
                    updatedContent.append("uuid=").append(newUuid).append('\n');
                    uuidWritten = true;
                }
                if (currentExtraDataSectionIndex == lastExtraDataSectionIndex && !wineVersionWritten) {
                    updatedContent.append(WINE_VERSION).append('=').append(container.getWineVersion()).append('\n');
                    wineVersionWritten = true;
                }
                extraDataFinalized = true;
            }
            if (!containerIdFound) {
                updatedContent.append("container_id:").append(newContainer.id).append("\n");
            }
            if (!extraDataFound) {
                updatedContent.append("[Extra Data]\n")
                        .append(RECORD_ID).append('=').append(newRecordId).append('\n')
                        .append("uuid=").append(newUuid).append('\n')
                        .append(WINE_VERSION).append('=').append(container.getWineVersion()).append('\n');
                recordIdWritten = true;
                uuidWritten = true;
                wineVersionWritten = true;
            }

            temporaryFile = Files.createTempFile(targetDirectory.toPath(), ".yurnlator-clone-", ".tmp").toFile();
            if (!FileUtils.writeString(temporaryFile, updatedContent.toString())) return false;
            // Move without REPLACE_EXISTING: a file created at the destination after the
            // initial check must never be overwritten by this clone.
            Files.move(temporaryFile.toPath(), newShortcutFile.toPath());
            temporaryFile = null;

            if (this.iconFile != null && this.iconFile.isFile()) {
                File newIconFile = new File(newContainer.getIconsDir(64), this.iconFile.getName());
                try {
                    FileUtils.copy(this.iconFile, newIconFile);
                } catch (Exception e) {
                    Log.w("Shortcut", "Could not copy shortcut icon while cloning", e);
                }
            }

            return true;
        } catch (Exception e) {
            Log.e("Shortcut", "Failed to clone shortcut to new container", e);
            return false;
        } finally {
            if (temporaryFile != null && temporaryFile.exists() && !temporaryFile.delete()) {
                Log.w("Shortcut", "Could not remove incomplete shortcut clone " + temporaryFile.getAbsolutePath());
            }
        }
    }

    public int getContainerId() {
        return container.id;
    }

    public String getExecutable() {
        String exe = "";
        try {
            List<String> lines = Files.readAllLines(file.toPath());
            for (String line : lines) {
                if (line.startsWith("Exec")) {
                    exe = line.substring(line.lastIndexOf("\\") + 1, line.length()).replaceAll("\\s+$", "");
                    break;
                }
            }
        }
        catch (IOException e) {
            throw new RuntimeException(e);
        }

        return exe;
    }

    public boolean getRendererNative() {
        String v = getExtra("rendererNative", null);
        return v != null ? v.equals("1") : container.isRendererNative();
    }
    public void setRendererNative(boolean v) { putExtra("rendererNative", v ? "1" : "0"); }

    public boolean getUseDisplayX() {
        String v = getExtra("useDisplayX", null);
        return v != null && v.equals("1");
    }
    public void setUseDisplayX(boolean v) { putExtra("useDisplayX", v ? "1" : "0"); }

    public boolean getTrueDisplayX() {
        String v = getExtra("trueDisplayX", null);
        return v != null ? v.equals("1") : container.getTrueDisplayX();
    }
    public void setTrueDisplayX(boolean v) { putExtra("trueDisplayX", v ? "1" : "0"); }

    public String getSurfaceFormat() {
        String v = getExtra("surfaceFormat", null);
        if (v == null || v.isEmpty()) return container.getSurfaceFormat();
        return Container.normalizeSurfaceFormat(v);
    }
    public void setSurfaceFormat(String value) {
        putExtra("surfaceFormat", Container.normalizeSurfaceFormat(value));
    }

    public boolean getDisplayXPerformanceMode() {
        String v = getExtra("displayXPerformanceMode", null);
        return v != null ? v.equals("1") : container.getDisplayXPerformanceMode();
    }
    public void setDisplayXPerformanceMode(boolean v) {
        putExtra("displayXPerformanceMode", v ? "1" : "0");
    }

    public boolean getDisplayXPresentAtRefreshRate() {
        String v = getExtra("displayXPresentAtRefreshRate", null);
        return v != null ? v.equals("1") : container.getDisplayXPresentAtRefreshRate();
    }
    public void setDisplayXPresentAtRefreshRate(boolean v) {
        putExtra("displayXPresentAtRefreshRate", v ? "1" : "0");
    }

    public String getRendererPresentMode() {
        String v = getExtra("rendererPresentMode", null);
        return v != null && !v.isEmpty() ? v : container.getRendererPresentMode();
    }
    public void setRendererPresentMode(String v) { putExtra("rendererPresentMode", v != null ? v : "fifo"); }

    public String getRendererDriverId() {
        String v = getExtra("rendererDriverId", null);
        return v != null ? v : container.getRendererDriverId();
    }
    public void setRendererDriverId(String v) { putExtra("rendererDriverId", v != null ? v : ""); }

    public int getRendererFilterMode() {
        String v = getExtra("rendererFilterMode", null);
        try { return v != null && !v.isEmpty() ? Integer.parseInt(v) : container.getRendererFilterMode(); }
        catch (NumberFormatException e) { return 0; }
    }
    public void setRendererFilterMode(int v) { putExtra("rendererFilterMode", String.valueOf(v)); }

    public boolean getRendererSwapRB() {
        String v = getExtra("rendererSwapRB", null);
        return v != null ? v.equals("1") : container.getRendererSwapRB();
    }
    public void setRendererSwapRB(boolean v) { putExtra("rendererSwapRB", v ? "1" : "0"); }
}
