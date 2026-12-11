package com.winlator.cmod.container;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.session.ProgramDllOverrides;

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
    public static final String CREATED_AS_COPY = "createdAsCopy";
    public final Container container;
    public final String name;
    public final String desktopName;
    public final String path;
    public Bitmap icon;
    public final File file;
    public File iconFile;
    public final String wmClass;
    private final JSONObject extraData = new JSONObject();
    private final Bitmap desktopIcon;
    private final File desktopIconFile;
    private String temporaryLibraryId;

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
            if (line.startsWith("[") && line.endsWith("]")) {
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

                            try {
                                if (potentialIcon.isFile()
                                        && iconDir.getCanonicalFile().equals(potentialIcon.getCanonicalFile().getParentFile())) {
                                    icon = BitmapFactory.decodeFile(potentialIcon.getPath());
                                    iconFile = potentialIcon;
                                    break;
                                }
                            } catch (IOException ignored) {
                                // The shortcut can still be displayed with its default icon.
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

        this.name = FileUtils.getBasename(file.getPath());
        this.desktopName = desktopName;

        this.desktopIcon = icon;
        this.desktopIconFile = iconFile;
        refreshRecordIcon();

        if (execArgs.contains("wine ")) {
            this.path = StringUtils.unescape(StringUtils.repairDroppedSpaces(execArgs.substring(execArgs.lastIndexOf("wine ") + 4)));
        } else {
            this.path = execArgs;
        }

        this.wmClass = wmClass;

        Container.checkObsoleteOrMissingProperties(extraData);
    }

    void refreshRecordIcon() {
        icon = desktopIcon;
        iconFile = desktopIconFile;
        for (String kind : ShortcutAssets.ICON_KINDS) {
            File candidate = ShortcutAssets.file(this, kind);
            if (candidate == null || !candidate.isFile()) continue;
            Bitmap bitmap = BitmapFactory.decodeFile(candidate.getPath());
            if (bitmap != null) {
                icon = bitmap;
                iconFile = candidate;
                break;
            }
        }
    }

    public String getCustomCoverArtPath() {
        File cover = ShortcutAssets.file(this, ShortcutAssets.COVER);
        return cover != null && cover.isFile() ? cover.getPath() : null;
    }

    public String getExtra(String name) { return getExtra(name, ""); }

    public String getRecordId() {
        return temporaryLibraryId == null ? getExtra(RECORD_ID) : "";
    }

    /** Physical owner of an installed library shortcut. Exports outside the library have no owner. */
    public String libraryRecordLocation() {
        try {
            File desktop = container.getDesktopDir().getCanonicalFile();
            File canonicalFile = file.getCanonicalFile();
            if (file.isFile() && !Files.isSymbolicLink(file.toPath()) && desktop.equals(canonicalFile.getParentFile())) {
                return container.id + "|" + canonicalFile.getPath();
            }
        } catch (IOException ignored) {}
        return null;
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
        File cover = ShortcutAssets.file(this, ShortcutAssets.COVER);
        if (cover == null) return false;
        File pending = null;
        try {
            Files.createDirectories(cover.getParentFile().toPath());
            pending = File.createTempFile("cover-", ".png", cover.getParentFile());
            if (!FileUtils.saveBitmapToFile(coverArt, pending) || pending.length() == 0) return false;
            Files.move(pending.toPath(), cover.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            Log.e("Shortcut", "Could not save cover art", e);
            return false;
        } finally {
            if (pending != null) pending.delete();
        }
    }

    public void removeCustomCoverArt() {
        File cover = ShortcutAssets.file(this, ShortcutAssets.COVER);
        if (cover != null && cover.exists() && !cover.delete()) return;
        putExtra("customCoverArtPath", null);
        saveData();
    }

    public boolean cloneToContainer(Container newContainer) {
        return cloneToContainer(newContainer, null);
    }

    public boolean cloneToContainer(Container newContainer, String replacementExecutable) {
        File temporaryFile = null;
        ArrayList<File> copiedAssets = new ArrayList<>();
        try {
            if (newContainer == null || this.container == null || this.file == null
                    || newContainer.id == this.container.id) return false;
            File newShortcutFile = new File(newContainer.getDesktopDir(), this.file.getName());
            if (this.file.getCanonicalFile().equals(newShortcutFile.getCanonicalFile())
                    || newShortcutFile.exists()) return false;
            File targetDirectory = newShortcutFile.getParentFile();
            if (targetDirectory == null || !targetDirectory.isDirectory()) return false;

            String dllRules = ProgramDllOverrides.forClone(this);
            ArrayList<String> lines = FileUtils.readLines(this.file);
            StringBuilder updatedContent = new StringBuilder();
            boolean containerIdFound = false;
            boolean extraDataFound = false;
            boolean extraDataFinalized = false;
            boolean recordIdWritten = false;
            boolean uuidWritten = false;
            boolean wineVersionWritten = false;
            boolean copyMarkerWritten = false;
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
                    if (section.equals("Extra Data") && lineIndex == lastExtraDataSectionIndex && dllRules != null) {
                        updatedContent.append(ProgramDllOverrides.KEY).append('=').append(dllRules).append('\n');
                    }
                    if (section.equals("Extra Data") && !copyMarkerWritten) {
                        updatedContent.append(CREATED_AS_COPY).append("=1\n");
                        copyMarkerWritten = true;
                    }
                    continue;
                }

                if (trimmed.startsWith("container_id:")) {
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
                    } else if (key.equals("customCoverArtPath") || key.equals(CREATED_AS_COPY)
                            || key.equals(ProgramDllOverrides.KEY) || key.equals(ProgramDllOverrides.APPLIED)) {
                        continue;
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
                        .append(CREATED_AS_COPY).append("=1\n")
                        .append(WINE_VERSION).append('=').append(container.getWineVersion()).append('\n');
                if (dllRules != null) {
                    updatedContent.append(ProgramDllOverrides.KEY).append('=').append(dllRules).append('\n');
                }
                recordIdWritten = true;
                uuidWritten = true;
                wineVersionWritten = true;
            }

            String desktop = updatedContent.toString();
            if (replacementExecutable != null) {
                desktop = com.winlator.cmod.ui.shortcut.ShortcutExe.withExecutable(desktop, replacementExecutable);
                if (desktop == null) return false;
            }
            temporaryFile = Files.createTempFile(targetDirectory.toPath(), ".yurnlator-clone-", ".tmp").toFile();
            if (!FileUtils.writeString(temporaryFile, desktop)) return false;
            ShortcutAssets.copyForClone(this, newContainer, newRecordId, copiedAssets);
            // Move without replacement so a concurrent creation cannot be overwritten.
            Files.move(temporaryFile.toPath(), newShortcutFile.toPath());
            temporaryFile = null;
            copiedAssets.clear();
            return true;
        } catch (Exception e) {
            Log.e("Shortcut", "Failed to clone shortcut to new container", e);
            return false;
        } finally {
            for (File asset : copiedAssets) {
                if (!asset.delete()) Log.w("Shortcut", "Could not clean failed clone asset " + asset);
            }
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
