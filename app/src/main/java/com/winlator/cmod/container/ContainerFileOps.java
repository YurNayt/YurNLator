package com.winlator.cmod.container;

import com.winlator.cmod.core.FileUtils;

import org.json.JSONObject;

import java.io.File;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.UUID;

/** Small filesystem operations shared by container recovery and removal. */
public final class ContainerFileOps {
    private static final String COPY_STATE_PREFIX = ".container-copy-state-";
    private static final String COPY_STATE_SUFFIX = ".json";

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

    public interface CopyRecoveryListener {
        void onRecoveryEvent(String operationId, String event, File path);
    }

    public static File createCopyOperationState(File home, int id, String name, String operationId) {
        if (home == null || id <= 0 || name == null || name.trim().isEmpty() || !isUuid(operationId)) return null;
        File state = copyOperationState(home, operationId);
        if (state.exists()) return null;
        JSONObject data = new JSONObject();
        try {
            data.put("id", id);
            data.put("operationId", operationId);
            data.put("name", name);
            data.put("format", 1);
        } catch (org.json.JSONException e) {
            return null;
        }
        return writeJsonAtomically(state, data.toString()) ? state : null;
    }

    public static boolean removeCopyOperationState(File state) {
        if (state == null) return false;
        if (!state.exists()) return true;
        return state.isFile() && state.delete() && !state.exists();
    }

    /**
     * Recovers only staging trees owned by a valid operation-state file. Unknown or active trees
     * are left untouched. A final container path is never removed by recovery.
     */
    public static int recoverIncompleteCopies(File home, String containerPrefix,
                                              Collection<String> activeOperationIds,
                                              DeleteOperation deleteOperation,
                                              CopyRecoveryListener listener) {
        if (home == null || containerPrefix == null || deleteOperation == null) return 0;
        File[] states = home.listFiles((dir, name) -> name.startsWith(COPY_STATE_PREFIX)
                && name.endsWith(COPY_STATE_SUFFIX));
        if (states == null) return 0;
        Set<String> active = activeOperationIds == null ? java.util.Collections.emptySet()
                : new HashSet<>(activeOperationIds);
        int recovered = 0;
        for (File state : states) {
            String operationId = operationIdFromState(state);
            try {
                if (!isUuid(operationId)) {
                    reportRecovery(listener, operationId, "invalid_state_name", state);
                    continue;
                }
                JSONObject data = new JSONObject(FileUtils.readString(state));
                int id = data.getInt("id");
                if (id <= 0 || !operationId.equals(data.getString("operationId"))
                        || data.optInt("format", -1) != 1) {
                    reportRecovery(listener, operationId, "invalid_state", state);
                    continue;
                }
                if (active.contains(operationId)) {
                    reportRecovery(listener, operationId, "active", state);
                    continue;
                }

                File canonicalHome = home.getCanonicalFile();
                File temporary = new File(home, ".container-copy-" + id + "-" + operationId);
                File target = new File(home, containerPrefix + "-" + id);
                if (!canonicalHome.equals(temporary.getCanonicalFile().getParentFile())
                        || !canonicalHome.equals(target.getCanonicalFile().getParentFile())
                        || !temporary.getName().equals(".container-copy-" + id + "-" + operationId)
                        || !target.getName().equals(containerPrefix + "-" + id)) {
                    reportRecovery(listener, operationId, "path_validation_failed", state);
                    continue;
                }
                if (target.exists() || FileUtils.isSymlink(target)) {
                    if (!temporary.exists() && !FileUtils.isSymlink(temporary) && target.isDirectory()
                            && hasIdentity(new File(target, ".container"), id, data.getString("name"), true)
                            && removeCopyOperationState(state)) {
                        recovered++;
                        reportRecovery(listener, operationId, "published_state_recovered", state);
                    } else {
                        reportRecovery(listener, operationId, "published_target_exists", state);
                    }
                    continue;
                }
                if (temporary.exists() || FileUtils.isSymlink(temporary)) {
                    if (!deleteOperation.delete(temporary) || temporary.exists() || FileUtils.isSymlink(temporary)) {
                        reportRecovery(listener, operationId, "staging_cleanup_failed", temporary);
                        continue;
                    }
                }
                if (removeCopyOperationState(state)) {
                    recovered++;
                    reportRecovery(listener, operationId, "recovered", state);
                } else {
                    reportRecovery(listener, operationId, "state_cleanup_failed", state);
                }
            } catch (Exception e) {
                reportRecovery(listener, operationId, "recovery_error_" + e.getClass().getSimpleName(), state);
            }
        }
        return recovered;
    }

    /** Recovers only strict, inactive staging directories used by settings-based creation. */
    public static int recoverIncompleteContainerCreations(File home, Collection<String> activeStagingNames,
                                                          DeleteOperation deleteOperation,
                                                          CopyRecoveryListener listener) {
        if (home == null || deleteOperation == null) return 0;
        File[] entries = home.listFiles((dir, name) -> name.startsWith(".container-create-"));
        if (entries == null) return 0;
        Set<String> active = activeStagingNames == null ? java.util.Collections.emptySet()
                : new HashSet<>(activeStagingNames);
        int recovered = 0;
        for (File entry : entries) {
            String name = entry.getName();
            String suffix = name.substring(".container-create-".length());
            int separator = suffix.indexOf('-');
            String idText = separator < 0 ? "" : suffix.substring(0, separator);
            String uuidText = separator < 0 ? "" : suffix.substring(separator + 1);
            int id;
            try {
                id = Integer.parseInt(idText);
            } catch (NumberFormatException e) {
                reportRecovery(listener, name, "invalid_staging_name", entry);
                continue;
            }
            if (id <= 0 || !isUuid(uuidText)) {
                reportRecovery(listener, name, "invalid_staging_name", entry);
                continue;
            }
            if (active.contains(name)) {
                reportRecovery(listener, name, "active_creation", entry);
                continue;
            }
            try {
                File canonicalHome = home.getCanonicalFile();
                File canonicalEntry = entry.getCanonicalFile();
                if (!canonicalHome.equals(canonicalEntry.getParentFile())
                        || !name.equals(".container-create-" + id + "-" + uuidText)
                        || !entry.isDirectory() || FileUtils.isSymlink(entry)) {
                    reportRecovery(listener, name, "staging_validation_failed", entry);
                    continue;
                }
                if (!deleteOperation.delete(entry) || entry.exists() || FileUtils.isSymlink(entry)) {
                    reportRecovery(listener, name, "staging_cleanup_failed", entry);
                    continue;
                }
                recovered++;
                reportRecovery(listener, name, "staging_recovered", entry);
            } catch (Exception e) {
                reportRecovery(listener, name, "staging_recovery_error_" + e.getClass().getSimpleName(), entry);
            }
        }
        return recovered;
    }

    private static File copyOperationState(File home, String operationId) {
        return new File(home, COPY_STATE_PREFIX + operationId + COPY_STATE_SUFFIX);
    }

    private static String operationIdFromState(File state) {
        String name = state.getName();
        return name.startsWith(COPY_STATE_PREFIX) && name.endsWith(COPY_STATE_SUFFIX)
                ? name.substring(COPY_STATE_PREFIX.length(), name.length() - COPY_STATE_SUFFIX.length()) : "";
    }

    private static boolean isUuid(String value) {
        try { return value != null && UUID.fromString(value).toString().equalsIgnoreCase(value); }
        catch (IllegalArgumentException e) { return false; }
    }

    private static void reportRecovery(CopyRecoveryListener listener, String operationId, String event, File path) {
        if (listener != null) listener.onRecoveryEvent(operationId, event, path);
    }

    public interface DeleteStageListener {
        void onStage(int containerId, String stage, long durationMs, boolean success, String error);
    }

    public static boolean deleteAndVerify(File target, DeleteOperation operation) {
        return deleteAndVerify(0, target, operation, null);
    }

    public static boolean deleteAndVerify(int containerId, File target, DeleteOperation operation,
                                          DeleteStageListener listener) {
        if (target == null || operation == null) return false;
        try {
            if (!target.exists() && !FileUtils.isSymlink(target)) {
                reportDeleteStage(listener, containerId, "precheck", 0, false, "path_already_absent");
                return false;
            }
        } catch (RuntimeException e) {
            reportDeleteStage(listener, containerId, "precheck", 0, false, e.getClass().getSimpleName());
            return false;
        }

        long started = System.nanoTime();
        boolean deleted = false;
        String deleteError = null;
        try {
            deleted = operation.delete(target);
            if (!deleted) deleteError = "delete_returned_false";
        } catch (RuntimeException e) {
            deleteError = e.getClass().getSimpleName();
        }
        long deleteDuration = elapsedMs(started);
        reportDeleteStage(listener, containerId, "recursive_delete", deleteDuration, deleted, deleteError);

        started = System.nanoTime();
        boolean absent = false;
        String verifyError = null;
        try {
            absent = !target.exists() && !FileUtils.isSymlink(target);
        } catch (RuntimeException e) {
            verifyError = e.getClass().getSimpleName();
        }
        if (!absent && verifyError == null) verifyError = "path_still_exists";
        reportDeleteStage(listener, containerId, "verify_absent", elapsedMs(started), absent, verifyError);
        return deleted && absent;
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static void reportDeleteStage(DeleteStageListener listener, int containerId, String stage,
                                          long durationMs, boolean success, String error) {
        if (listener != null) listener.onStage(containerId, stage, durationMs, success, error);
    }
}
