package com.winlator.cmod.session;

import android.content.Intent;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;

import java.io.File;

/**
 * YurNLator base, part 10: what the game screen was opened for, from its intent: the container
 * (its id, else the one the game's .desktop file names), the game's shortcut and its name.
 * Moved out of the game screen's onCreate.
 */
public final class LaunchTarget {
    private static final String TAG = "LaunchTarget";

    public final Container container;
    /** Null when the container's desktop was opened without a game. */
    public final Shortcut shortcut;
    private LaunchTarget(Container container, Shortcut shortcut) {
        this.container = container;
        this.shortcut = shortcut;
    }

    /** Null when the requested container or shortcut is unavailable (the screen then closes). */
    public static LaunchTarget resolve(Intent intent, ContainerManager containerManager) {
        String shortcutPath = intent.getStringExtra("shortcut_path");
        boolean hasShortcut = intent.hasExtra("shortcut_path");
        if (hasShortcut && !isValidShortcutPath(shortcutPath)) {
            Log.w(TAG, "Refusing to launch missing or invalid shortcut: " + shortcutPath);
            return null;
        }

        int containerId = intent.getIntExtra("container_id", 0);
        if (containerId == 0 && hasShortcut) containerId = DesktopFile.containerId(new File(shortcutPath));

        Container container = containerManager.getContainerById(containerId);
        Log.d(TAG, "container " + containerId + (container == null ? " not found" : "") + ", shortcut " + shortcutPath);
        if (container == null) return null;
        Shortcut shortcut = hasShortcut ? new Shortcut(container, new File(shortcutPath)) : null;
        if (shortcut != null && shortcut.libraryRecordLocation() != null) {
            String location = shortcut.libraryRecordLocation();
            shortcut = containerManager.loadShortcuts().stream()
                    .filter(candidate -> location.equals(candidate.libraryRecordLocation()))
                    .findFirst().orElse(null);
            if (shortcut == null) return null;
        }
        return new LaunchTarget(container, shortcut);
    }

    /** A present shortcut extra must resolve to a real desktop file; absence still means container launch. */
    public static boolean isValidShortcutPath(String shortcutPath) {
        if (shortcutPath == null || shortcutPath.trim().isEmpty()) return false;
        File file = new File(shortcutPath);
        return file.isFile() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".desktop");
    }
}
