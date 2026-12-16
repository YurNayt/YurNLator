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
import com.winlator.cmod.core.SaveBackup;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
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
    private static final Set<String> ACTIVE_SETTINGS_STAGING_NAMES = new HashSet<>();
    private static final Set<Integer> COPYING_DATA_SOURCES = new HashSet<>();
    private static final Map<Integer, Integer> ACTIVE_CONTAINER_COUNTS = new HashMap<>();
    private static boolean copyRecoveryScheduled;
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
        scheduleCopyRecovery();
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
                loadConfiguration(container, new JSONObject(config));
                containers.add(container);
            } catch (Exception e) {
                invalidContainerIds.add(id);
                Log.e("ContainerManager", "Unable to load container " + id + " from " + configFile.getAbsolutePath(), e);
            }
        }
    }

    private static void loadConfiguration(Container container, JSONObject data) throws JSONException {
        if (data.has("id") && data.getInt("id") != container.id) throw new JSONException("Container id does not match directory");
        if (data.has("emulator") && (!(data.opt("emulator") instanceof String)
                || data.optString("emulator").trim().isEmpty())) throw new JSONException("Invalid emulator setting");
        container.loadData(data);
    }

    public Container recoveryBackup(int id) {
        Container candidate = new Container(id, this);
        candidate.setRootDir(getContainerDirectory(id));
        JSONObject data = ContainerConfigStore.readBackup(candidate.getConfigFile(), id);
        if (data == null) return null;
        try {
            loadConfiguration(candidate, data);
            return candidate;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Restore settings only. Do not initialize, migrate or replace the existing Wine prefix. */
    public boolean recoverConfiguration(int id, String runtime, String name, boolean fromBackup) {
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (!invalidContainerIds.contains(id) || RESERVED_CONTAINER_IDS.contains(id)
                    || ACTIVE_CONTAINER_COUNTS.getOrDefault(id, 0) > 0 || COPYING_DATA_SOURCES.contains(id)) return false;
            File dir = getContainerDirectory(id);
            try {
                if (!dir.getCanonicalFile().equals(new File(homeDir.getCanonicalFile(), dir.getName()))
                        || !new File(dir, ".wine/drive_c").isDirectory()) return false;
                Container candidate = recoveryBackup(id);
                if (fromBackup) {
                    if (candidate == null || !candidate.getName().equals(name)
                            || !candidate.getWineVersion().equals(runtime)) return false;
                } else {
                    if (candidate != null || name.trim().isEmpty() || isContainerNameTakenLocked(name.trim(), dir)) return false;
                    ContentsManager contents = new ContentsManager(context);
                    contents.syncContents();
                    WineInfo info = WineInfo.installedRuntime(context, contents, runtime);
                    if (info == null) return false;
                    candidate = new Container(id, this);
                    candidate.setRootDir(dir);
                    candidate.setName(name.trim());
                    candidate.setWineVersion(runtime);
                    candidate.setEmulator(info.isArm64EC() ? "FEXCore" : "Box64");
                    candidate.setFEXCoreVersion(com.winlator.cmod.core.DefaultVersion.FEXCORE);
                    candidate.setBox64Version(info.isArm64EC() ? com.winlator.cmod.core.DefaultVersion.WOWBOX64
                            : com.winlator.cmod.core.DefaultVersion.BOX64);
                    candidate.setDXWrapperConfig(Container.DEFAULT_DXWRAPPERCONFIG);
                    candidate.setEnvVars(com.winlator.cmod.core.GpuProfileManager.defaultEnvVars(context));
                    candidate.setGraphicsDriverConfig(com.winlator.cmod.core.GpuProfileManager.defaultGraphicsDriverConfig(context)
                            .replace(";version=;", ";version=System;"));
                }
                synchronized (ContainerConfigStore.class) {
                    File primary = candidate.getConfigFile();
                    if (java.nio.file.Files.isSymbolicLink(primary.toPath())) return false;
                    if (primary.isFile()) {
                        String current = new String(java.nio.file.Files.readAllBytes(primary.toPath()),
                                java.nio.charset.StandardCharsets.UTF_8);
                        try {
                            JSONObject data = new JSONObject(current);
                            if (data.has("id") && data.optInt("id", -1) != id) return false;
                            loadConfiguration(new Container(id, this), data);
                            return false; // Another writer already repaired the configuration.
                        } catch (JSONException damaged) {
                            // Preserve even a partial or zero-filled configuration for later inspection.
                        }
                    }
                    ContainerConfigStore.preserveDamaged(primary);
                    return candidate.saveData();
                }
            } catch (Exception e) {
                Log.e("ContainerManager", "Unable to recover settings for container " + id, e);
                return false;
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


    public boolean activateContainer(Container container) {
        if (container == null) return false;
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (COPYING_DATA_SOURCES.contains(container.id)) return false;
            container.setRootDir(getContainerDirectory(container.id));
            WineThemeManager.getUserWallpaperFile(context);

            File alias = new File(homeDir, ImageFs.USER);
            if (alias.exists() && !FileUtils.isSymlink(alias) && alias.isDirectory()) {
                Log.w("ContainerManager", "Repairing stale real xuser directory before activation");
                if (!FileUtils.delete(alias)) {
                    Log.e("ContainerManager", "Unable to remove stale xuser directory: " + alias.getAbsolutePath());
                    return false;
                }
            } else if (alias.exists() && !alias.delete()) {
                Log.e("ContainerManager", "Unable to remove stale xuser alias: " + alias.getAbsolutePath());
                return false;
            }

            FileUtils.symlink("./" + ImageFs.USER + "-" + container.id, alias.getPath());
            if (!FileUtils.isSymlink(alias)) {
                Log.e("ContainerManager", "Unable to activate container: xuser alias was not created for container " + container.id);
                return false;
            }
            ACTIVE_CONTAINER_COUNTS.put(container.id, ACTIVE_CONTAINER_COUNTS.getOrDefault(container.id, 0) + 1);
            return true;
        }
    }

    public void deactivateContainer(int containerId) {
        synchronized (CONTAINER_MUTATION_LOCK) {
            int count = ACTIVE_CONTAINER_COUNTS.getOrDefault(containerId, 0);
            if (count <= 1) ACTIVE_CONTAINER_COUNTS.remove(containerId);
            else ACTIVE_CONTAINER_COUNTS.put(containerId, count - 1);
        }
    }

    public void createContainerAsync(final JSONObject data, ContentsManager contentsManager, Callback<Container> callback) {
        final Handler handler = new Handler();
        Executors.newSingleThreadExecutor().execute(() -> {
            final Container container = createContainer(data, contentsManager);
            handler.post(() -> callback.call(container));
        });
    }

    /** Creates a new editor container while reserving its display name against concurrent creation. */
    public void createContainerFromEditorAsync(final JSONObject data, ContentsManager contentsManager,
                                                Callback<ContainerCreationResult> callback) {
        final Handler handler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean[] nameTaken = {false};
            Container created = createContainer(data, contentsManager, null, nameTaken);
            ContainerCreationResult result = created != null
                    ? new ContainerCreationResult(created, ContainerCreationStatus.CREATED)
                    : new ContainerCreationResult(null, nameTaken[0]
                            ? ContainerCreationStatus.NAME_TAKEN : ContainerCreationStatus.FAILED);
            handler.post(() -> callback.call(result));
        });
    }

    /** Creates a settings-based copy in a hidden staging directory and publishes it only when ready. */
    public ContainerCreationHandle createContainerFromSettingsAsync(final JSONObject data,
                                                                      ContentsManager contentsManager,
                                                                      int savesFromId,
                                                                      ContainerShortcutCopy.Plan shortcutPlan,
                                                                      ContainerComponentCopy.Plan componentPlan,
                                                                      Callback<ContainerCreationResult> callback) {
        final Handler handler = new Handler(Looper.getMainLooper());
        final ContainerCreationHandle handle = new ContainerCreationHandle(savesFromId, shortcutPlan, componentPlan);
        Thread worker = new Thread(() -> {
            Container created = null;
            ContainerCreationStatus status;
            try {
                boolean[] nameTaken = {false};
                created = createContainer(data, contentsManager, handle, nameTaken);
                if (created != null) status = handle.successStatus;
                else if (nameTaken[0]) status = ContainerCreationStatus.NAME_TAKEN;
                else if (handle.isCancelled()) status = ContainerCreationStatus.CANCELLED;
                else status = handle.failureStatus;
            } finally {
                handle.finish();
            }
            final ContainerCreationResult result = new ContainerCreationResult(created, status, handle.skippedShortcuts);
            handler.post(() -> callback.call(result));
        }, "ContainerSettingsCopy");
        handle.start(worker);
        return handle;
    }

    public enum ContainerCreationStatus {
        CREATED, CREATED_WITHOUT_SAVES, NAME_TAKEN, SOURCE_ACTIVE, NO_SPACE,
        SAVES_FAILED, SHORTCUTS_FAILED, COMPONENTS_FAILED, SHORTCUT_PLAN_CHANGED, FAILED, CANCELLED
    }

    private boolean copyStagedData(Container staged, ContainerCreationHandle handle) {
        int sourceId = handle.shortcutPlan != null ? handle.shortcutPlan.getSourceId()
                : handle.componentPlan != null ? handle.componentPlan.getSourceId() : handle.savesFromId;
        if (sourceId == 0) return true;
        if (handle.savesFromId != 0 && handle.savesFromId != sourceId
                || handle.shortcutPlan != null && handle.shortcutPlan.getSourceId() != sourceId
                || handle.componentPlan != null && !handle.componentPlan.getNames().isEmpty()
                        && handle.componentPlan.getSourceId() != sourceId) return false;
        Container source = getContainerById(sourceId);
        if (source == null || !source.getConfigFile().isFile()) return false;
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (ACTIVE_CONTAINER_COUNTS.getOrDefault(sourceId, 0) > 0
                    || !COPYING_DATA_SOURCES.add(sourceId)) {
                handle.failureStatus = ContainerCreationStatus.SOURCE_ACTIVE;
                return false;
            }
        }
        try {
            if (handle.shortcutPlan != null) {
                handle.failureStatus = ContainerCreationStatus.SHORTCUTS_FAILED;
                handle.skippedShortcuts = ContainerShortcutCopy.transfer(source, staged, handle.shortcutPlan);
                handle.failureStatus = ContainerCreationStatus.FAILED;
            }
            if (handle.savesFromId != 0) {
                handle.failureStatus = ContainerCreationStatus.SAVES_FAILED;
                switch (SaveBackup.copyToFreshPrefix(source, staged)) {
                    case NO_FILES:
                        handle.successStatus = ContainerCreationStatus.CREATED_WITHOUT_SAVES;
                        break;
                    case NO_SPACE:
                        handle.failureStatus = ContainerCreationStatus.NO_SPACE;
                        return false;
                    case COPIED:
                        break;
                }
                handle.failureStatus = ContainerCreationStatus.FAILED;
            }
            if (handle.componentPlan != null && !handle.componentPlan.getNames().isEmpty()) {
                handle.failureStatus = ContainerCreationStatus.COMPONENTS_FAILED;
                ContainerComponentCopy.install(context, source, staged, handle.componentPlan);
                handle.failureStatus = ContainerCreationStatus.FAILED;
            }
            return true;
        } catch (ContainerShortcutCopy.NotEnoughSpace error) {
            handle.failureStatus = ContainerCreationStatus.NO_SPACE;
            return false;
        } catch (ContainerShortcutCopy.PlanChanged error) {
            handle.failureStatus = ContainerCreationStatus.SHORTCUT_PLAN_CHANGED;
            return false;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException error) {
            Log.e("ContainerManager", "Unable to transfer data from container " + sourceId, error);
            return false;
        } finally {
            synchronized (CONTAINER_MUTATION_LOCK) {
                COPYING_DATA_SOURCES.remove(sourceId);
            }
        }
    }

    public static final class ContainerCreationResult {
        public final Container container;
        public final ContainerCreationStatus status;
        public final List<String> skippedShortcuts;

        private ContainerCreationResult(Container container, ContainerCreationStatus status) {
            this(container, status, java.util.Collections.emptyList());
        }

        private ContainerCreationResult(Container container, ContainerCreationStatus status, List<String> skippedShortcuts) {
            this.container = container;
            this.status = status;
            this.skippedShortcuts = skippedShortcuts;
        }
    }

    public static final class ContainerCreationHandle {
        private final int savesFromId;
        private final ContainerShortcutCopy.Plan shortcutPlan;
        private final ContainerComponentCopy.Plan componentPlan;
        private List<String> skippedShortcuts = java.util.Collections.emptyList();
        private Thread worker;
        private boolean cancelled;
        private boolean publishing;
        private boolean finished;
        private ContainerCreationStatus successStatus = ContainerCreationStatus.CREATED;
        private ContainerCreationStatus failureStatus = ContainerCreationStatus.FAILED;

        private ContainerCreationHandle(int savesFromId, ContainerShortcutCopy.Plan shortcutPlan,
                                        ContainerComponentCopy.Plan componentPlan) {
            this.savesFromId = savesFromId;
            this.shortcutPlan = shortcutPlan;
            this.componentPlan = componentPlan;
        }

        private synchronized void start(Thread thread) {
            worker = thread;
            thread.start();
        }

        public synchronized boolean cancel() {
            if (cancelled || publishing || finished) return false;
            cancelled = true;
            if (worker != null) worker.interrupt();
            return true;
        }

        public synchronized boolean isCancelled() {
            return cancelled;
        }

        private synchronized boolean beginPublishing() {
            if (cancelled) return false;
            publishing = true;
            return true;
        }

        private synchronized void finish() {
            finished = true;
            worker = null;
        }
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
        return createContainer(data, contentsManager, null, null);
    }

    private Container createContainer(JSONObject data, ContentsManager contentsManager,
                                      ContainerCreationHandle handle, boolean[] nameTaken) {
        boolean staged = handle != null;
        File stagingDir = null;
        boolean saved = false;
        int id = -1;
        String reservedName = null;
        String stagingName = null;
        try {
            if (handle != null && handle.isCancelled()) return null;
            if (staged || nameTaken != null) {
                String requestedName = data.optString("name", "").trim();
                if (!reserveContainerName(requestedName)) {
                    if (nameTaken != null) nameTaken[0] = true;
                    Log.w("ContainerManager", "Container copy name is already in use: " + requestedName);
                    return null;
                }
                reservedName = requestedName;
            }
            id = reserveNextContainerId();
            data.put("id", id);
            com.winlator.cmod.components.ComponentInstallRecords.reset(context, id);

            File targetDir = getContainerDirectory(id);
            File workingDir = staged
                    ? new File(homeDir, ".container-create-" + id + "-" + UUID.randomUUID())
                    : targetDir;
            if (staged) {
                if (workingDir.exists() || FileUtils.isSymlink(workingDir)) return null;
                synchronized (CONTAINER_MUTATION_LOCK) {
                    ACTIVE_SETTINGS_STAGING_NAMES.add(workingDir.getName());
                }
                stagingDir = workingDir;
                stagingName = workingDir.getName();
            }
            if (!workingDir.mkdirs()) {
                Log.e("ContainerManager", "Unable to create container directory: " + workingDir);
                return null;
            }

            Container container = new Container(id, this);
            container.setRootDir(workingDir);
            if (!data.has("cross86Preset")) {
                container.setCross86Preset(com.winlator.cmod.core.Cross86Presets.forNewContainer(context));
            }
            container.loadData(data);
            container.setWineVersion(data.getString("wineVersion"));

            if (handle != null && handle.isCancelled()) return null;
            if (!extractContainerPatternFile(container, container.getWineVersion(), contentsManager, workingDir, null)) {
                Log.e("ContainerManager", "Unable to prepare prefix for " + container.getWineVersion());
                return null;
            }
            if (handle != null && handle.isCancelled()) return null;
            if (staged) {
                String mouseWarp = container.getExtra("mouseWarpOverride");
                if (!mouseWarp.isEmpty()) {
                    File userRegistry = new File(workingDir, ".wine/user.reg");
                    if (!userRegistry.isFile()) return null;
                    WineRegistryEditor registry = new WineRegistryEditor(userRegistry);
                    try (WineRegistryEditor editor = registry) {
                        editor.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", mouseWarp);
                    }
                    if (!registry.wasSuccessful()) return null;
                }
                if (!copyStagedData(container, handle)) return null;
                if (handle.isCancelled()) return null;
            }
            if (!container.saveData() || !ContainerFileOps.hasIdentity(container.getConfigFile(), id,
                    container.getName(), staged)) {
                Log.e("ContainerManager", "Unable to verify saved container " + id);
                return null;
            }

            if (staged) {
                if (targetDir.exists() || !handle.beginPublishing()) return null;
                try {
                    Files.move(workingDir.toPath(), targetDir.toPath(), StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(workingDir.toPath(), targetDir.toPath());
                }
                stagingDir = null;
                container.setRootDir(targetDir);
            }

            synchronized (CONTAINER_MUTATION_LOCK) {
                maxContainerId = Math.max(maxContainerId, id);
                containers.add(container);
            }
            saved = true;
            return container;
        } catch (Exception e) {
            Log.e("ContainerManager", "Unable to create container for " + data.optString("wineVersion"), e);
            return null;
        } finally {
            if (!saved && stagingDir != null
                    && (stagingDir.exists() || FileUtils.isSymlink(stagingDir))) {
                if (!FileUtils.delete(stagingDir) || stagingDir.exists() || FileUtils.isSymlink(stagingDir)) {
                    Log.e("ContainerManager", "Unable to remove incomplete container staging directory: "
                            + stagingDir.getAbsolutePath());
                }
            }
            if (id > 0) {
                if (!saved) {
                    try {
                        com.winlator.cmod.components.ComponentInstallRecords.reset(context, id);
                    } catch (Exception e) {
                        Log.w("ContainerManager", "Unable to clear failed container component records for " + id, e);
                    }
                }
                releaseContainerId(id);
            }
            if (reservedName != null) releaseContainerName(reservedName);
            if (stagingName != null) {
                synchronized (CONTAINER_MUTATION_LOCK) {
                    ACTIVE_SETTINGS_STAGING_NAMES.remove(stagingName);
                }
            }
        }
    }

    public boolean isContainerNameTaken(String requestedName) {
        if (requestedName == null || requestedName.trim().isEmpty()) return false;
        synchronized (CONTAINER_MUTATION_LOCK) {
            return isContainerNameTakenLocked(requestedName.trim());
        }
    }

    private boolean isContainerNameTakenLocked(String requestedName) {
        return isContainerNameTakenLocked(requestedName, null);
    }

    private boolean isContainerNameTakenLocked(String requestedName, File recovering) {
        String normalized = requestedName.toLowerCase(java.util.Locale.ROOT);
        if (RESERVED_CONTAINER_NAMES.contains(normalized)) return true;
        for (Container container : containers) {
            if (container.getName().equalsIgnoreCase(requestedName)) return true;
        }
        File[] directories = homeDir.listFiles();
        if (directories != null) for (File directory : directories) {
            if (recovering != null) {
                try {
                    if (directory.getCanonicalFile().equals(recovering.getCanonicalFile())) continue;
                } catch (java.io.IOException ignored) {
                    return true;
                }
            }
            File config = new File(directory, ".container");
            if (!config.isFile()) continue;
            try {
                String existingName = new JSONObject(FileUtils.readString(config)).optString("name");
                if (existingName.equalsIgnoreCase(requestedName)) return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private boolean reserveContainerName(String requestedName) {
        if (requestedName == null || requestedName.trim().isEmpty()) return false;
        String trimmed = requestedName.trim();
        String normalized = trimmed.toLowerCase(java.util.Locale.ROOT);
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (isContainerNameTakenLocked(trimmed)) return false;
            RESERVED_CONTAINER_NAMES.add(normalized);
            return true;
        }
    }

    private void releaseContainerName(String name) {
        synchronized (CONTAINER_MUTATION_LOCK) {
            RESERVED_CONTAINER_NAMES.remove(name.trim().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private void scheduleCopyRecovery() {
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (copyRecoveryScheduled) return;
            copyRecoveryScheduled = true;
        }
        Thread recovery = new Thread(() -> {
            synchronized (CONTAINER_MUTATION_LOCK) {
                ContainerFileOps.recoverIncompleteCopies(homeDir, ImageFs.USER,
                        java.util.Collections.emptySet(), FileUtils::delete, (operationId, event, path) -> {
                            if ("recovered".equals(event) || "published_state_recovered".equals(event))
                                Log.i("ContainerManager", "Copy recovery event=" + event + " operation=" + operationId);
                            else Log.w("ContainerManager", "Copy recovery left state unchanged; event=" + event
                                    + " operation=" + operationId + " path=" + path.getAbsolutePath());
                        });
                ContainerFileOps.recoverIncompleteContainerCreations(homeDir,
                        ACTIVE_SETTINGS_STAGING_NAMES, FileUtils::delete,
                        (stagingName, event, path) -> {
                            if ("staging_recovered".equals(event))
                                Log.i("ContainerManager", "Settings creation recovery event=" + event
                                        + " staging=" + stagingName);
                            else Log.w("ContainerManager", "Settings creation recovery left state unchanged; event="
                                    + event + " staging=" + stagingName + " path=" + path.getAbsolutePath());
                        });
            }
        }, "ContainerCopyRecovery");
        recovery.setDaemon(true);
        recovery.start();
    }

    public String suggestCopyName(String sourceName) {
        String base = sourceName == null || sourceName.trim().isEmpty() ? "Container" : sourceName.trim();
        int suffix = 2;
        String candidate = base + " (" + suffix + ")";
        while (isContainerNameTaken(candidate)) candidate = base + " (" + ++suffix + ")";
        return candidate;
    }

    private boolean removeContainer(int containerId) {
        long started = System.nanoTime();
        boolean removed = false;
        String error = null;
        try {
            if (containerId <= 0) return false;
            File target = getContainerDirectory(containerId);
            File canonicalHome = homeDir.getCanonicalFile();
            File canonicalTarget = target.getCanonicalFile();
            if (!canonicalHome.equals(canonicalTarget.getParentFile())
                    || !canonicalTarget.getName().equals(ImageFs.USER + "-" + containerId)) return false;
            synchronized (CONTAINER_MUTATION_LOCK) {
                if (!target.exists() && !FileUtils.isSymlink(target)) return false;
                if (ACTIVE_CONTAINER_COUNTS.getOrDefault(containerId, 0) > 0
                        || COPYING_DATA_SOURCES.contains(containerId)) return false;
                Container existing = getContainerById(containerId);
                Container backupSource = existing != null ? existing : new Container(containerId, this);
                backupSource.setRootDir(target);
                com.winlator.cmod.core.SaveBackup.backup(backupSource, com.winlator.cmod.core.SaveBackup.Reason.REMOVE);
                if (!ContainerFileOps.deleteAndVerify(containerId, target, FileUtils::delete,
                        (id, stage, durationMs, success, stageError) -> Log.i("ContainerManager",
                                "remove stage; id=" + id + " stage=" + stage + " duration_ms=" + durationMs
                                        + " result=" + (success ? "ok" : "failed")
                                        + (stageError == null ? "" : " error=" + stageError)))) return false;
                containers.removeIf(container -> container.id == containerId);
                invalidContainerIds.remove(Integer.valueOf(containerId));
                try {
                    com.winlator.cmod.components.ComponentInstallRecords.reset(context, containerId);
                } catch (Exception e) {
                    Log.w("ContainerManager", "Unable to clear component records for removed container " + containerId
                            + " error=" + e.getClass().getSimpleName());
                }
                removed = true;
                return true;
            }
        } catch (Exception e) {
            error = e.getClass().getSimpleName();
            Log.e("ContainerManager", "Unable to safely remove container " + containerId + " error=" + error);
            return false;
        } finally {
            Log.i("ContainerManager", "remove stage=total id=" + containerId + " duration_ms="
                    + ((System.nanoTime() - started) / 1_000_000L) + " result=" + (removed ? "ok" : "failed")
                    + (error == null ? "" : " error=" + error));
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
            com.winlator.cmod.session.RecordPlaytime.migrate(context, shortcuts);
            ShortcutAssets.migrate(context, shortcuts);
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

    public boolean repairRegistry(int id, String runtime, List<String> confirmed) {
        Container container = getContainerById(id);
        if (container == null || !runtime.equals(container.getWineVersion()) || confirmed.isEmpty()) return false;
        synchronized (CONTAINER_MUTATION_LOCK) {
            if (ACTIVE_CONTAINER_COUNTS.getOrDefault(id, 0) > 0 || RESERVED_CONTAINER_IDS.contains(id)
                    || !COPYING_DATA_SOURCES.add(id)) return false;
        }
        File stage = null;
        try {
            File root = getContainerDirectory(id);
            File wine = new File(root, ".wine");
            if (Files.isSymbolicLink(root.toPath()) || !RegistryRecovery.damaged(wine).equals(confirmed)
                    || !new File(wine, "drive_c").isDirectory()) return false;
            ContentsManager contents = new ContentsManager(context);
            contents.syncContents();
            WineInfo info = WineInfo.installedRuntime(context, contents, runtime);
            if (info == null) return false;
            stage = Files.createTempDirectory(root.toPath(), ".reg-repair-").toFile();
            final File staging = stage;
            List<String> missing = new ArrayList<>();
            for (String name : confirmed) {
                File saved = new File(wine, name + ".before-switch");
                if (RegistryRecovery.usable(saved)) Files.copy(saved.toPath(), new File(stage, name).toPath());
                else missing.add(name);
            }
            if (!missing.isEmpty()) {
                OnExtractFileListener onlyRegistry = (file, size) -> {
                    if (!missing.contains(file.getName()) || !file.getParentFile().getName().equals(".wine")) return null;
                    return new File(staging, file.getName());
                };
                File pack = new File(info.path, "prefixPack.txz");
                boolean extracted = pack.isFile()
                        ? TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, pack, stage, onlyRegistry)
                        : TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                                runtime + "_container_pattern.tzst", stage, onlyRegistry);
                if (!extracted) return false;
            }
            RegistryRecovery.restore(wine, stage, confirmed, () -> {
                for (String key : new String[]{"imgVersion", "dxwrapper", "wincomponents", "startupSelection", "desktopTheme"})
                    container.putExtra(key, null);
                return container.saveData();
            });
            return true;
        } catch (Exception e) {
            Log.e("ContainerManager", "Registry recovery failed for " + id, e);
            return false;
        } finally {
            synchronized (CONTAINER_MUTATION_LOCK) { COPYING_DATA_SOURCES.remove(id); }
            if (stage != null) FileUtils.delete(stage);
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
