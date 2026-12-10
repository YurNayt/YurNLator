package com.winlator.cmod.session;

import com.winlator.cmod.core.KeyValueSet;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Per-component applied values and membership in the currently selected component set. */
final class WinComponentsProgress {
    interface ComponentInstaller { boolean install(String id, String value); }
    interface ProgressWriter { boolean save(Map<String, String> installed, Set<String> active); }

    private WinComponentsProgress() {}

    static HashMap<String, String> parseList(String list) {
        HashMap<String, String> result = new HashMap<>();
        for (String[] pair : new KeyValueSet(list)) {
            if (!pair[0].isEmpty()) result.put(pair[0], pair[1]);
        }
        return result;
    }

    static HashSet<String> activeFromLegacyProgress(Map<String, String> installed) {
        HashSet<String> active = new HashSet<>();
        for (Map.Entry<String, String> entry : installed.entrySet()) {
            if ("0".equals(entry.getValue()) || "1".equals(entry.getValue())) active.add(entry.getKey());
        }
        return active;
    }

    static boolean allApplied(String wanted, Map<String, String> installed, Set<String> active) {
        HashMap<String, String> desired = parseList(wanted);
        if (!active.equals(desired.keySet())) return false;
        for (Map.Entry<String, String> entry : desired.entrySet()) {
            if (!entry.getValue().equals(installed.get(entry.getKey()))) return false;
        }
        return true;
    }

    /** Deactivated components retain installation history but are re-applied if selected again. */
    static boolean applyPending(String wanted, Map<String, String> installed, Set<String> active,
                                boolean persistBeforeApply, ComponentInstaller installer, ProgressWriter writer) {
        if (persistBeforeApply && !writer.save(new HashMap<>(installed), new HashSet<>(active))) return false;
        HashMap<String, String> desired = parseList(wanted);
        HashSet<String> nextActive = new HashSet<>(active);
        nextActive.retainAll(desired.keySet());
        if (!nextActive.equals(active)) {
            active.clear();
            active.addAll(nextActive);
            if (!writer.save(new HashMap<>(installed), new HashSet<>(active))) return false;
        }

        boolean allSucceeded = true;
        for (Map.Entry<String, String> entry : desired.entrySet()) {
            String id = entry.getKey();
            String value = entry.getValue();
            if (active.contains(id) && value.equals(installed.get(id))) continue;

            String oldValue = installed.get(id);
            boolean hadPrevious = installed.containsKey(id);
            boolean wasActive = active.contains(id);
            installed.put(id, "pending:" + value);
            active.remove(id);
            if (!writer.save(new HashMap<>(installed), new HashSet<>(active))) {
                restore(installed, id, oldValue, hadPrevious);
                if (wasActive) active.add(id);
                allSucceeded = false;
                continue;
            }
            if (!installer.install(id, value)) {
                allSucceeded = false;
                continue;
            }

            installed.put(id, value);
            active.add(id);
            if (!writer.save(new HashMap<>(installed), new HashSet<>(active))) {
                installed.put(id, "pending:" + value);
                active.remove(id);
                allSucceeded = false;
            }
        }
        return allSucceeded;
    }

    private static void restore(Map<String, String> installed, String id, String previous, boolean hadPrevious) {
        if (hadPrevious) installed.put(id, previous);
        else installed.remove(id);
    }
}
