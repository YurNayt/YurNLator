package com.winlator.cmod.container;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.winlator.cmod.R;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.MSLink;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.xenvironment.ImageFs;


import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Executors;

public class ContainerManager {
    private static final Object SHORTCUT_LOAD_LOCK = new Object();
    private static final Object CONTAINER_MUTATION_LOCK = new Object();
    private static final Set<Integer> RESERVED_CONTAINER_IDS = new HashSet<>();
    private static final Set<String> RESERVED_CONTAINER_NAMES = new HashSet<>();
    private final ArrayList<Container> containers = new ArrayList<>();
    private final ArrayList<Integer> invalidContainerIds = new ArrayList<>();
    private int maxContainerId = 0;
    private final File homeDir;
    private final Context context;

    private boolean isInitialized = false; // New flag to track initialization

    public ContainerManager(Context context) {
        this.context = context;
        File rootDir = ImageFs.find(context).getRootDir();
        homeDir = new File(rootDir, "home");
        loadContainers();
        isInitialized = true;
    }

    // Check if the ContainerManager is fully initialized
    public boolean isInitialized() {
        return isInitialized;
    }

    public ArrayList<Container> getContainers() {
        return containers;
    }

    // Load valid containers independently so one damaged .container file cannot hide the rest.
    private void loadContainers() {
        containers.clear();
        invalidContainerIds.clear();
        maxContainerId = 0;

        File[] files = homeDir.listFiles();
        if (files == null) {
            Log.e("ContainerManager", "Unable to list container home directory: " + homeDir.getAbsolutePath());
            return;
        }
        for (File file : files) {
            if (!file.isDirectory()) continue;
            String prefix = ImageFs.USER + "-";
            if (!file.getName().startsWith(prefix)) continue;
            String suffix = file.getName().substring(prefix.length());
            if (!suffix.matches("[0-9]+")) continue;

            final int id;
            try {
                id = Integer.parseInt(suffix);
            } catch (NumberFormatException e) {
                Log.e("ContainerManager", "Invalid container directory id: " + file.getAbsolutePath(), e);
                continue;
            }
            if (id <= 0 || !file.getName().equals(prefix + id)) continue;
            maxContainerId = Math.max(maxContainerId, id);
            synchronized (CONTAINER_MUTATION_LOCK) {
                if (RESERVED_CONTAINER_IDS.contains(id)) continue;
            }

            Container container = new Container(id, this);
            container.setRootDir(file);
            File configFile = container.getConfigFile();
            try {
                if (!configFile.isFile() || configFile.length() == 0) {
                    invalidContainerIds.add(id);
                    continue;
                }
                String config = FileUtils.readString(configFile);
                if (config == null || config.trim().isEmpty()) throw new JSONException("Empty container configuration");
                JSONObject data = new JSONObject(config);
                if (data.has("id") && data.getInt("id") != id) throw new JSONException("Container id does not match directory");
                if (data.has("emulator") && (!(data.opt("emulator") instanceof String)
                        || data.optString("emulator").trim().isEmpty())) throw new JSONException("Invalid emulator setting");
                container.loadData(data);
                containers.add(container);
            } catch (Exception e) {
                invalidContainerIds.add(id);
                Log.e("ContainerManager", "Unable to load container " + id + " from " + configFile.getAbsolutePath(), e);
            }
        }
    }

    /** Containers whose numeric directory exists but whose configuration cannot be loaded. */
    public ArrayList<Container> getInvalidContainers() {
        ArrayList<Container> result = new ArrayList<>();
        for (int id : invalidContainerIds) {
            Container container = new Container(id, this);
            container.setRootDir(new File(homeDir, ImageFs.USER + "-" + id));
            container.setConfigurationValid(false);
            result.add(container);
        }
        return result;
    }


    public Context getContext() {
        return context;
    }


    public void activateContainer(Container container) {
        container.setRootDir(new File(homeDir, ImageFs.USER+"-"+container.id));

        WineThemeManager.getUserWallpaperFile(context);

        File file = new File(homeDir, ImageFs.USER);
        if (file.exists() && !FileUtils.isSymlink(file) && file.isDirectory()) {
            Log.w("ContainerManager", "Repairing stale real xuser directory before activation");
            if (!FileUtils.delete(file)) {
                Log.e("ContainerManager", "Unable to remove stale xuser directory: " + file.getAbsolutePath());
            }
        }
        else if (file.exists() && !file.delete()) {
            Log.e("ContainerManager", "Unable to remove stale xuser alias: " + file.getAbsolutePath());
        }

        FileUtils.symlink("./"+ImageFs.USER+"-"+container.id, file.getPath());
        if (!FileUtils.isSymlink(file)) {
            Log.e("ContainerManager", "Unable to activate container: xuser alias was not created for container " + container.id);
        }
    }

    public void createContainerAsync(final JSONObject data, ContentsManager contentsManager, Callback<Container> callback) {
        final Handler handler = new Handler();
        Executors.newSingleThreadExecutor().execute(() -> {
            final Container container = createContainer(data, contentsManager);
            handler.post(() -> callback.call(container));
        });
    }

    public void duplicateContainerAsync(Container container, Callback<Container> callback) {
        final Handler handler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            Container duplicate = null;
            try {
                duplicate = duplicateContainer(container);
            } catch (Exception e) {
                Log.e("ContainerManager", "Unable to duplicate container " + (container != null ? container.id : "null"), e);
            }
            Container result = duplicate;
            handler.post(() -> callback.call(result));
        });
    }

    public void removeContainerAsync(int containerId, Callback<Boolean> callback) {
        final Handler handler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean removed = false;
            try {
                removed = removeContainer(containerId);
            } catch (Exception e) {
                Log.e("ContainerManager", "Unable to remove container " + containerId, e);
            }
            boolean result = removed;
            handler.post(() -> callback.call(result));
        });
    }

    private File getContainerDirectory(int id) {
        return new File(homeDir, ImageFs.USER + "-" + id);
    }

    private int reserveNextContainerId() {
        synchronized (CONTAINER_MUTATION_LOCK) {
            int id = findNextContainerId();
            RESERVED_CONTAINER_IDS.add(id);
            return id;
        }
    }

    private void releaseContainerId(int id) {
        synchronized (CONTAINER_MUTATION_LOCK) {
            RESERVED_CONTAINER_IDS.remove(id);
        }
    }

    private int findNextContainerId() {
        synchronized (CONTAINER_MUTATION_LOCK) {
            int id = Math.max(1, maxContainerId + 1);
            while (new File(homeDir, ImageFs.USER + "-" + id).exists() || RESERVED_CONTAINER_IDS.contains(id)) id++;
            return id;
        }
    }

    private Container createContainer(JSONObject data, ContentsManager contentsManager) {
        File containerDir = null;
        boolean saved = false;
        int id = reserveNextContainerId();
        try {
            data.put("id", id);
            // Container ids are reused: the components record of an old container must not carry over.
            com.winlator.cmod.components.ComponentInstallRecords.reset(context, id);

            File target = getContainerDirectory(id);
            if (!target.mkdirs()) {
                Log.e("ContainerManager", "Unable to create container directory: " + target);
                return null;
            }
            containerDir = target;

            Container container = new Container(id, this);
            container.setRootDir(containerDir);
            container.loadData(data);

            container.setWineVersion(data.getString("wineVersion"));

            if (!extractContainerPatternFile(container, container.getWineVersion(), contentsManager, containerDir, null)) {
                Log.e("ContainerManager", "Unable to prepare prefix for " + container.getWineVersion());
                return null;
            }

            if (!container.saveData() || !ContainerFileOps.hasIdentity(container.getConfigFile(), id, container.getName(), false)) {
                Log.e("ContainerManager", "Unable to verify saved container " + id);
                return null;
            }
            maxContainerId = Math.max(maxContainerId, id);
            containers.add(container);
            saved = true;
            return container;
        } catch (JSONException | RuntimeException e) {
            Log.e("ContainerManager", "Unable to create container for " + data.optString("wineVersion"), e);
        } finally {
            if (!saved && containerDir != null) FileUtils.delete(containerDir);
            releaseContainerId(id);
        }
        return null;
    }

    private Container duplicateContainer(Container srcContainer) {
        if (srcContainer == null || !srcContainer.isConfigurationValid()) return null;

        int id;
        String copyName;
        File temporaryDir;
        synchronized (CONTAINER_MUTATION_LOCK) {
            id = findNextContainerId();
            RESERVED_CONTAINER_IDS.add(id);
            try {
                copyName = uniqueCopyName(srcContainer.getName());
                RESERVED_CONTAINER_NAMES.add(copyName);
                temporaryDir = new File(homeDir, ".container-copy-" + id + "-" + UUID.randomUUID());
            } catch (RuntimeException e) {
                RESERVED_CONTAINER_IDS.remove(id);
                throw e;
            }
        }

        boolean published = false;
        try {
            File sourceDir = getContainerDirectory(srcContainer.id);
            if (!sourceDir.getCanonicalFile().equals(srcContainer.getRootDir().getCanonicalFile())) return null;
            if (!FileUtils.copy(sourceDir, temporaryDir, file -> FileUtils.chmod(file, 0771))) {
                Log.e("ContainerManager", "Container copy did not complete: " + sourceDir.getAbsolutePath());
                return null;
            }

            File configFile = new File(temporaryDir, ".container");
            String sourceConfig = FileUtils.readString(configFile);
            if (sourceConfig == null || sourceConfig.trim().isEmpty()) return null;
            JSONObject sourceData = new JSONObject(sourceConfig);
            if (sourceData.has("id") && sourceData.getInt("id") != srcContainer.id) return null;
            JSONObject data = ContainerFileOps.prepareCopyConfig(sourceData, id, copyName);
            if (!ContainerFileOps.writeJsonAtomically(configFile, data.toString())) return null;
            if (!ContainerFileOps.hasIdentity(configFile, id, copyName, true)) return null;
            JSONObject savedData = new JSONObject(FileUtils.readString(configFile));
            if (!ContainerFileOps.preservesSettings(sourceData, savedData)) return null;

            Container duplicate = new Container(id, this);
            duplicate.setRootDir(getContainerDirectory(id));
            duplicate.loadData(savedData);
            if (duplicate.getEmulator() == null || duplicate.getEmulator().trim().isEmpty()) return null;

            File finalDir = getContainerDirectory(id);
            if (!ContainerFileOps.publishCopiedDirectory(temporaryDir, finalDir)) return null;
            duplicate.setRootDir(finalDir);
            published = true;
            synchronized (CONTAINER_MUTATION_LOCK) {
                maxContainerId = Math.max(maxContainerId, id);
                containers.add(duplicate);
            }
            com.winlator.cmod.components.ComponentInstallRecords.copy(context, srcContainer.id, id);
            return duplicate;
        } catch (Exception e) {
            Log.e("ContainerManager", "Unable to duplicate container " + srcContainer.id, e);
            return null;
        } finally {
            if (!published) {
                try {
                    com.winlator.cmod.components.ComponentInstallRecords.reset(context, id);
                } catch (Exception e) {
                    Log.w("ContainerManager", "Unable to clear pending component records for " + id, e);
                }
                if ((temporaryDir.exists() || FileUtils.isSymlink(temporaryDir)) && !FileUtils.delete(temporaryDir)) {
                    Log.e("ContainerManager", "Unable to clean incomplete copy " + temporaryDir.getAbsolutePath());
                }
            }
            synchronized (CONTAINER_MUTATION_LOCK) {
                RESERVED_CONTAINER_IDS.remove(id);
                RESERVED_CONTAINER_NAMES.remove(copyName);
            }
        }
    }

    private String uniqueCopyName(String sourceName) {
        Set<String> existing = new HashSet<>();
        for (Container container : containers) existing.add(container.getName());
        existing.addAll(RESERVED_CONTAINER_NAMES);
        File[] directories = homeDir.listFiles();
        if (directories != null) for (File dir : directories) {
            File config = new File(dir, ".container");
            if (!config.isFile()) continue;
            try {
                String name = new JSONObject(FileUtils.readString(config)).optString("name");
                if (!name.isEmpty()) existing.add(name);
            } catch (Exception ignored) {}
        }
        return ContainerFileOps.uniqueCopyName(sourceName, context.getString(R.string._copy), existing);
    }

    private boolean removeContainer(int containerId) {
        if (containerId <= 0) return false;
        File target = getContainerDirectory(containerId);
        try {
            File canonicalHome = homeDir.getCanonicalFile();
            File canonicalTarget = target.getCanonicalFile();
            if (!canonicalHome.equals(canonicalTarget.getParentFile())
                    || !canonicalTarget.getName().equals(ImageFs.USER + "-" + containerId)) return false;
            synchronized (CONTAINER_MUTATION_LOCK) {
                if (!target.exists() && !FileUtils.isSymlink(target)) return false;
                Container existing = getContainerById(containerId);
                Container backupSource = existing != null ? existing : new Container(containerId, this);
                backupSource.setRootDir(target);
                com.winlator.cmod.core.SaveBackup.backup(backupSource, com.winlator.cmod.core.SaveBackup.Reason.REMOVE);
                if (!ContainerFileOps.deleteAndVerify(target, FileUtils::delete)) return false;
                containers.removeIf(container -> container.id == containerId);
                invalidContainerIds.remove(Integer.valueOf(containerId));
                try {
                    com.winlator.cmod.components.ComponentInstallRecords.reset(context, containerId);
                } catch (Exception e) {
                    Log.w("ContainerManager", "Unable to clear component records for removed container " + containerId, e);
                }
                return true;
            }
        } catch (Exception e) {
            Log.e("ContainerManager", "Unable to safely remove container " + containerId, e);
            return false;
        }
    }


    public ArrayList<Shortcut> loadShortcuts() {
        synchronized (SHORTCUT_LOAD_LOCK) {
            ArrayList<Shortcut> shortcuts = new ArrayList<>();
            ArrayList<Container> orderedContainers = new ArrayList<>(containers);
            orderedContainers.sort(Comparator.comparingInt(container -> container.id));
            for (Container container : orderedContainers) {
                loadContainerShortcuts(container, shortcuts);
            }

            shortcuts.sort(Comparator.comparing((Shortcut shortcut) -> shortcut.file.getAbsolutePath()));
            migrateShortcutRecordIds(shortcuts);
            migrateDuplicateShortcutUuids(shortcuts);
            for (Shortcut shortcut : shortcuts) {
                if (!shortcut.getRecordId().isEmpty()) shortcut.pinWineVersion();
            }
            shortcuts.sort(Comparator.comparing((Shortcut shortcut) -> shortcut.name)
                    .thenComparing(shortcut -> shortcut.file.getAbsolutePath()));
            return shortcuts;
        }
    }

    private void loadContainerShortcuts(Container container, ArrayList<Shortcut> shortcuts) {
        File[] links = container.getDesktopDir().listFiles((dir, name) -> name.endsWith(".lnk"));
        if (links != null) for (File link : links) {
            File desktop = new File(link.getParentFile(), FileUtils.getBasename(link.getName()) + ".desktop");
            if (!desktop.isFile()) MSLink.createDesktopFile(link, context);
        }
        File[] files = container.getDesktopDir().listFiles((dir, name) -> name.endsWith(".desktop"));
        if (files != null) {
            java.util.Arrays.sort(files, Comparator.comparing(File::getAbsolutePath));
        }
        if (files != null) for (File file : files) {
            Shortcut shortcut = new Shortcut(container, file);
            shortcuts.add(shortcut);
        }
    }

    private void migrateShortcutRecordIds(ArrayList<Shortcut> shortcuts) {
        Set<String> reservedIds = new HashSet<>();
        for (Shortcut shortcut : shortcuts) {
            String id = shortcut.getRecordId();
            if (isCanonicalUuid(id)) reservedIds.add(id.toLowerCase(java.util.Locale.ROOT));
        }

        Set<String> usedIds = new HashSet<>();
        for (Shortcut shortcut : shortcuts) {
            String recordId = shortcut.getRecordId();
            if (isCanonicalUuid(recordId) && usedIds.add(recordId.toLowerCase(java.util.Locale.ROOT))) continue;

            String newId;
            do {
                newId = UUID.randomUUID().toString();
            } while (!reservedIds.add(newId));
            if (!shortcut.setRecordId(newId)) {
                shortcut.markRecordIdUnavailable();
                Log.e("ContainerManager", "Unable to persist recordId for " + shortcut.file.getAbsolutePath());
            }
        }
    }

    private boolean isCanonicalUuid(String value) {
        if (value == null) return false;
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void migrateDuplicateShortcutUuids(ArrayList<Shortcut> shortcuts) {
        ShortcutManager shortcutManager = context.getSystemService(ShortcutManager.class);
        if (shortcutManager == null) {
            Log.e("ContainerManager", "Cannot migrate duplicate shortcut UUIDs: ShortcutManager unavailable");
            return;
        }

        List<ShortcutInfo> pinnedShortcuts;
        try {
            pinnedShortcuts = shortcutManager.getPinnedShortcuts();
        } catch (Exception e) {
            Log.e("ContainerManager", "Cannot inspect pinned shortcuts; UUID migration skipped", e);
            return;
        }

        Map<String, List<Shortcut>> groups = new TreeMap<>();
        Set<String> usedUuids = new HashSet<>();
        for (Shortcut shortcut : shortcuts) {
            String uuid = shortcut.getExtra("uuid");
            if (uuid == null || uuid.trim().isEmpty()) continue;
            String normalizedUuid = uuid.toLowerCase(java.util.Locale.ROOT);
            usedUuids.add(normalizedUuid);
            groups.computeIfAbsent(normalizedUuid, ignored -> new ArrayList<>()).add(shortcut);
        }

        Comparator<Shortcut> stableOrder = Comparator
                .comparingInt((Shortcut shortcut) -> shortcut.container.id)
                .thenComparing(shortcut -> shortcut.file.getAbsolutePath());
        for (Map.Entry<String, List<Shortcut>> entry : groups.entrySet()) {
            List<Shortcut> group = entry.getValue();
            if (group.size() < 2) continue;
            group.sort(stableOrder);
            String duplicatedUuid = group.get(0).getExtra("uuid");
            Set<String> uuidRepresentations = new HashSet<>();
            for (Shortcut candidate : group) uuidRepresentations.add(candidate.getExtra("uuid"));
            if (uuidRepresentations.size() != 1) {
                Log.w("ContainerManager", "Leaving duplicate shortcut UUID group unchanged because its UUID strings differ: "
                        + entry.getKey());
                continue;
            }
            List<ShortcutInfo> matchingPins = new ArrayList<>();
            for (ShortcutInfo pinned : pinnedShortcuts) {
                if (duplicatedUuid.equals(pinned.getId())) matchingPins.add(pinned);
            }

            Shortcut owner = matchingPins.isEmpty()
                    ? group.get(0)
                    : resolvePinnedUuidOwner(group, matchingPins);
            if (owner == null) {
                Log.w("ContainerManager", "Leaving ambiguous duplicate shortcut UUID " + duplicatedUuid
                        + " unchanged; no pinned Intent uniquely identifies its owner");
                continue;
            }

            LinkedHashMap<Shortcut, byte[]> originalFiles = new LinkedHashMap<>();
            Map<Shortcut, String> originalUuids = new HashMap<>();
            boolean groupFailed = false;
            for (Shortcut shortcut : group) {
                if (shortcut == owner) continue;
                String newUuid;
                do {
                    newUuid = UUID.randomUUID().toString();
                } while (!usedUuids.add(newUuid.toLowerCase(java.util.Locale.ROOT)));

                try {
                    byte[] original = Files.readAllBytes(shortcut.file.toPath());
                    byte[] updated = replaceExtraUuid(original, newUuid);
                    if (updated == null) throw new IOException("UUID key not found in [Extra Data]");
                    originalFiles.put(shortcut, original);
                    originalUuids.put(shortcut, shortcut.getExtra("uuid"));
                    if (!writeFileAtomically(shortcut.file, updated)) {
                        throw new IOException("Could not atomically replace shortcut file");
                    }
                    shortcut.putExtra("uuid", newUuid);
                } catch (Exception e) {
                    Log.e("ContainerManager", "UUID migration failed for " + shortcut.file.getAbsolutePath(), e);
                    groupFailed = true;
                    break;
                }
            }

            if (groupFailed) {
                for (Map.Entry<Shortcut, byte[]> changed : originalFiles.entrySet()) {
                    Shortcut shortcut = changed.getKey();
                    if (writeFileAtomically(shortcut.file, changed.getValue())) {
                        shortcut.putExtra("uuid", originalUuids.get(shortcut));
                    } else {
                        Log.e("ContainerManager", "Could not roll back UUID migration for "
                                + shortcut.file.getAbsolutePath());
                    }
                }
            }
        }
    }

    private Shortcut resolvePinnedUuidOwner(List<Shortcut> candidates, List<ShortcutInfo> matchingPins) {
        Shortcut resolvedOwner = null;
        for (ShortcutInfo pinned : matchingPins) {
            try {
                Intent[] intents = pinned.getIntents();
                Intent intent;
                if (intents != null && intents.length > 0) {
                    intent = intents[intents.length - 1];
                } else {
                    intent = pinned.getIntent();
                }
                if (intent == null) return null;

                boolean hasPath = intent.hasExtra("shortcut_path");
                boolean hasContainerId = intent.hasExtra("container_id");
                if (!hasPath && !hasContainerId) return null;

                Shortcut pathMatch = null;
                if (hasPath) {
                    String path = intent.getStringExtra("shortcut_path");
                    if (path == null || path.isEmpty()) return null;
                    for (Shortcut candidate : candidates) {
                        if (candidate.file.getAbsolutePath().equals(new File(path).getAbsolutePath())) {
                            if (pathMatch != null) return null;
                            pathMatch = candidate;
                        }
                    }
                    if (pathMatch == null) return null;
                }

                Shortcut containerMatch = null;
                if (hasContainerId) {
                    int containerId = intent.getIntExtra("container_id", Integer.MIN_VALUE);
                    for (Shortcut candidate : candidates) {
                        if (candidate.container.id == containerId) {
                            if (containerMatch != null) return null;
                            containerMatch = candidate;
                        }
                    }
                    if (containerMatch == null) return null;
                }

                Shortcut owner = hasPath && hasContainerId
                        ? (pathMatch == containerMatch ? pathMatch : null)
                        : (hasPath ? pathMatch : containerMatch);
                if (owner == null || (resolvedOwner != null && resolvedOwner != owner)) return null;
                resolvedOwner = owner;
            } catch (Exception e) {
                Log.w("ContainerManager", "Malformed pinned shortcut Intent for UUID " + pinned.getId(), e);
                return null;
            }
        }
        return resolvedOwner;
    }

    /** Replaces every uuid key inside Extra Data while preserving every other byte. */
    private byte[] replaceExtraUuid(byte[] original, String newUuid) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(original.length + 36);
        String section = "";
        boolean uuidFound = false;
        int start = 0;
        while (start < original.length) {
            int lineEnd = start;
            while (lineEnd < original.length && original[lineEnd] != '\n' && original[lineEnd] != '\r') lineEnd++;
            int end = lineEnd;
            if (end < original.length && original[end] == '\r') end++;
            if (end < original.length && original[end] == '\n') end++;

            String rawLine = new String(original, start, lineEnd - start, StandardCharsets.UTF_8);
            String trimmed = rawLine.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1);
                output.write(original, start, end - start);
            } else if (section.equals("Extra Data")) {
                int separator = trimmed.indexOf('=');
                if (separator > 0 && trimmed.substring(0, separator).equals("uuid")) {
                    int prefixLength = 0;
                    while (prefixLength < rawLine.length() && rawLine.charAt(prefixLength) <= ' ') prefixLength++;
                    int valueEnd = rawLine.length();
                    while (valueEnd > prefixLength && rawLine.charAt(valueEnd - 1) <= ' ') valueEnd--;
                    String updatedLine = rawLine.substring(0, prefixLength) + "uuid=" + newUuid
                            + rawLine.substring(valueEnd);
                    output.write(updatedLine.getBytes(StandardCharsets.UTF_8));
                    output.write(original, lineEnd, end - lineEnd);
                    uuidFound = true;
                } else {
                    output.write(original, start, end - start);
                }
            } else {
                output.write(original, start, end - start);
            }
            start = end;
        }
        return uuidFound ? output.toByteArray() : null;
    }

    private boolean writeFileAtomically(File target, byte[] data) {
        File temporary = new File(target.getParentFile(), ".uuid-migration-" + UUID.randomUUID() + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(data);
                output.getFD().sync();
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception e) {
            Log.e("ContainerManager", "Could not safely write " + target.getAbsolutePath(), e);
            return false;
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                Log.w("ContainerManager", "Could not remove UUID migration temp " + temporary.getAbsolutePath());
            }
        }
    }

    public int getNextContainerId() {
        return findNextContainerId();
    }

    public Container getContainerById(int id) {
        for (Container container : containers) if (container.id == id) return container;
        return null;
    }

    private void extractCommonDlls(WineInfo wineInfo, String srcName, String dstName, File containerDir, OnExtractFileListener onExtractFileListener) throws JSONException {
        extractCommonDlls(wineInfo, srcName, dstName, containerDir, onExtractFileListener, false);
    }

    private void extractCommonDlls(WineInfo wineInfo, String srcName, String dstName, File containerDir, OnExtractFileListener onExtractFileListener, boolean overwrite) throws JSONException {
        File srcDir = new File(wineInfo.path + "/lib/wine/" + srcName);

        File staleIcuDll = new File(containerDir, ".wine/drive_c/windows/" + dstName + "/icu.dll");
        if (staleIcuDll.exists() && !FileUtils.delete(staleIcuDll))
            throw new JSONException("Could not remove incompatible " + dstName + "/icu.dll");

        File[] srcfiles = srcDir.listFiles(file -> file.isFile());
        if (srcfiles == null) throw new JSONException("Missing Wine files");

        for (File file : srcfiles) {
            String dllName = file.getName();
            if (dllName.equals("iexplore.exe") && wineInfo.isArm64EC() && srcName.equals("aarch64-windows"))
                file = new File(wineInfo.path + "/lib/wine/" + "i386-windows/iexplore.exe");
            if (dllName.equals("tabtip.exe") || dllName.equals("icu.dll"))
                continue;
            File dstFile = new File(containerDir, ".wine/drive_c/windows/" + dstName + "/" + dllName);
            if (dstFile.exists() && !overwrite) continue;
            if (onExtractFileListener != null ) {
                dstFile = onExtractFileListener.onExtractFile(dstFile, 0);
                if (dstFile == null) continue;
            }
            FileUtils.copy(file, dstFile);
        }
    }

    public boolean extractContainerPatternFile(Container container, String wineVersion, ContentsManager contentsManager, File containerDir, OnExtractFileListener onExtractFileListener) {
        WineInfo wineInfo = WineInfo.fromIdentifier(context, contentsManager, wineVersion);
        if (wineInfo.path == null || wineInfo.path.isEmpty()) return false;
        String containerPattern = wineVersion + "_container_pattern.tzst";
        boolean result = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, containerPattern, containerDir, onExtractFileListener);

        if (!result) {
            File containerPatternFile = new File(wineInfo.path + "/prefixPack.txz");
            result = TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, containerPatternFile, containerDir);
        }

        if (result) {
            try {
                if (wineInfo.isArm64EC())
                    extractCommonDlls(wineInfo, "aarch64-windows", "system32", containerDir, onExtractFileListener); // arm64ec only
                else
                    extractCommonDlls(wineInfo, "x86_64-windows", "system32", containerDir, onExtractFileListener);

                extractCommonDlls(wineInfo, "i386-windows", "syswow64", containerDir, onExtractFileListener);
            }
            catch (JSONException e) {
                Log.e("ContainerManager", "Unable to prepare Wine files for " + wineVersion, e);
                return false;
            }
        }
   
        return result;
    }

    /**
     * YurNLator: switch an existing container to another Wine / Proton build.
     * Games, saves, settings and the registry stay; Wine's own DLLs in system32 / syswow64
     * are replaced with the new build's (like Bannerlator's "Update layer"). The registry
     * files are copied to *.reg.before-switch first, so the old state can be restored.
     */
    public boolean switchWineVersion(Container container, String newWineVersion, ContentsManager contentsManager) {
        WineInfo wineInfo = WineInfo.fromIdentifier(context, contentsManager, newWineVersion);
        if (wineInfo.path == null || wineInfo.path.isEmpty()) return false;
        // Legacy shortcuts keep the previous default even if the library has not been opened yet.
        loadContainerShortcuts(container, new ArrayList<>());
        // The saves first, outside the container (Download/YurNLator/Saves).
        com.winlator.cmod.core.SaveBackup.backup(container, com.winlator.cmod.core.SaveBackup.Reason.PROTON);
        File containerDir = container.getRootDir();
        File wineDir = new File(containerDir, ".wine");
        for (String reg : new String[]{"system.reg", "user.reg", "userdef.reg"}) {
            File src = new File(wineDir, reg);
            if (src.isFile()) FileUtils.copy(src, new File(wineDir, reg + ".before-switch"));
        }
        try {
            extractCommonDlls(wineInfo, wineInfo.isArm64EC() ? "aarch64-windows" : "x86_64-windows", "system32", containerDir, null, true);
            extractCommonDlls(wineInfo, "i386-windows", "syswow64", containerDir, null, true);
        } catch (JSONException e) {
            Log.e("ContainerManager", "Switching Wine failed: " + e.getMessage());
            return false;
        }
        // Wine's own upgrade path: without the stamp, the next start runs the prefix update
        // (wineboot --update) for the new version: registry defaults, fonts, system files.
        File stamp = new File(wineDir, ".update-timestamp");
        if (stamp.exists() && !stamp.delete()) Log.w("ContainerManager", "Could not remove .update-timestamp");
        container.setWineVersion(newWineVersion);
        container.putExtra("prefixWineVersion", newWineVersion);
        container.saveData();
        return true;
    }

    public boolean prepareWineRuntime(Container container, String identifier, WineInfo wine, ContentsManager contents) {
        String previousId = container.getExtra("prefixWineVersion", container.getWineVersion());
        if (identifier.equals(previousId)) return true;
        WineInfo previous = WineInfo.installedRuntime(context, contents, previousId);
        File prefix = new File(container.getRootDir(), ".wine");
        try {
            updateWineDlls(prefix, wine, previous, "system32", wine.isArm64EC() ? "aarch64-windows" : "x86_64-windows",
                    previous != null && previous.isArm64EC() ? "aarch64-windows" : "x86_64-windows");
            updateWineDlls(prefix, wine, previous, "syswow64", "i386-windows", "i386-windows");
            java.nio.file.Files.deleteIfExists(new File(prefix, ".update-timestamp").toPath());
        } catch (java.io.IOException e) {
            Log.e("ContainerManager", "Could not prepare Wine prefix for " + identifier, e);
            return false;
        }
        container.putExtra("prefixWineVersion", identifier);
        container.saveData();
        return true;
    }

    private void updateWineDlls(File prefix, WineInfo wine, WineInfo previous, String dest, String arch, String oldArch)
            throws java.io.IOException {
        File[] files = new File(wine.path, "lib/wine/" + arch).listFiles(File::isFile);
        if (files == null) throw new java.io.IOException("Missing Wine files for " + arch);
        File previousDir = previous != null ? new File(previous.path, "lib/wine/" + oldArch) : null;
        File dir = new File(prefix, "drive_c/windows/" + dest);
        java.nio.file.Files.createDirectories(dir.toPath());
        for (File file : files) {
            String name = file.getName();
            if (name.equals("tabtip.exe") || name.equals("icu.dll")) continue;
            File target = new File(dir, name);
            // Keep user-installed DLLs and graphics wrappers in the shared prefix.
            if (target.exists() && (previousDir == null || !sameWineFile(target, new File(previousDir, name)))) continue;
            File source = wine.isArm64EC() && arch.equals("aarch64-windows") && name.equals("iexplore.exe")
                    ? new File(wine.path, "lib/wine/i386-windows/iexplore.exe") : file;
            if (!source.isFile()) continue;
            java.nio.file.Path tmp = java.nio.file.Files.createTempFile(dir.toPath(), ".wine-runtime-", ".tmp");
            try {
                java.nio.file.Files.copy(source.toPath(), tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                java.nio.file.Files.move(tmp, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                java.nio.file.Files.deleteIfExists(tmp);
            }
        }
    }

    private boolean sameWineFile(File file, File builtin) throws java.io.IOException {
        if (!builtin.isFile() || !file.isFile() || file.length() != builtin.length()) return false;
        try (java.io.DataInputStream a = new java.io.DataInputStream(new java.io.FileInputStream(file));
             java.io.DataInputStream b = new java.io.DataInputStream(new java.io.FileInputStream(builtin))) {
            byte[] left = new byte[16384], right = new byte[left.length];
            for (long remaining = file.length(); remaining > 0; ) {
                int count = (int)Math.min(remaining, left.length);
                a.readFully(left, 0, count);
                b.readFully(right, 0, count);
                for (int i = 0; i < count; i++) if (left[i] != right[i]) return false;
                remaining -= count;
            }
        }
        return true;
    }

    public Container getContainerForShortcut(Shortcut shortcut) {
        // Search for the container by its ID
        for (Container container : containers) {
            if (container.id == shortcut.getContainerId()) {
                return container;
            }
        }
        return null;  // Return null if no matching container is found
    }

    // Utility method to run on UI thread
    private void runOnUiThread(Runnable action) {
        new Handler(Looper.getMainLooper()).post(action);
    }



}
