package com.winlator.cmod.session;

import java.io.File;

/** Verifies restoration of a runtime DLL, or removes a stale wrapper when Wine lacks that DLL. */
final class OriginalDllRestorer {
    interface Copier { boolean copy(File source, File destination); }

    private OriginalDllRestorer() {}

    static boolean restore(File source, File destination, Copier copier) {
        if (source.isFile()) return copyAndVerify(source, destination, copier);
        return !destination.exists() || (destination.delete() && !destination.exists());
    }

    static boolean copyAndVerify(File source, File destination, Copier copier) {
        if (!copier.copy(source, destination)) return false;
        return destination.isFile() && destination.length() == source.length();
    }
}
