package com.winlator.cmod.container;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.Iterator;
import java.util.Set;
import java.util.Arrays;
import java.util.HashSet;

/** Builds settings for a new container without carrying the source Wine prefix or applied-state flags. */
public final class ContainerSettingsCopy {
    private static final Set<String> PREFIX_STATE_KEYS = new HashSet<>(Arrays.asList(
            "imgVersion",
            "installedOpenGLDriver",
            "prefixWineVersion",
            "graphicsDriver",
            "dxwrapper",
            "wincomponents",
            "desktopTheme",
            "startupSelection",
            "box64Version",
            "fexcoreVersion",
            "fexcoreBundledRevision"
    ));

    private ContainerSettingsCopy() {}

    public static JSONObject prepareForCopy(JSONObject source, JSONObject edited, String newName,
                                            boolean copyWindowsComponents) throws JSONException {
        JSONObject data = edited == null ? prepare(source, newName) : mergeEdited(source, edited, newName);
        if (!copyWindowsComponents) {
            data.remove("dxcomponents");
            data.put("wincomponents", Container.DEFAULT_WINCOMPONENTS);
        }
        return data;
    }

    /** Keeps user-configured fields and extras, but assigns a fresh identity and prefix state. */
    public static JSONObject prepare(JSONObject source, String newName) throws JSONException {
        if (source == null || newName == null || newName.trim().isEmpty())
            throw new JSONException("Invalid source settings or new container name");

        JSONObject result = new JSONObject(source.toString());
        result.remove("id");
        if (result.has("dxcomponents")) {
            result.put("wincomponents", result.remove("dxcomponents"));
        }
        result.put("name", newName.trim());
        JSONObject extraData = result.optJSONObject("extraData");
        if (extraData != null) {
            for (String key : PREFIX_STATE_KEYS) extraData.remove(key);
            result.put("extraData", extraData);
        }
        return result;
    }

    /** Overlays the editor's visible values while retaining other safe source settings/extras. */
    public static JSONObject mergeEdited(JSONObject source, JSONObject edited, String newName)
            throws JSONException {
        if (edited == null) throw new JSONException("Missing edited container settings");
        JSONObject result = prepare(source, newName);
        JSONObject editedExtra = edited.optJSONObject("extraData");
        Iterator<String> keys = edited.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if ("id".equals(key) || "name".equals(key) || "extraData".equals(key)) continue;
            result.put(key, edited.get(key));
        }
        if (editedExtra != null) {
            JSONObject mergedExtra = result.optJSONObject("extraData");
            if (mergedExtra == null) mergedExtra = new JSONObject();
            Iterator<String> extraKeys = editedExtra.keys();
            while (extraKeys.hasNext()) {
                String key = extraKeys.next();
                if (!PREFIX_STATE_KEYS.contains(key)) mergedExtra.put(key, editedExtra.get(key));
            }
            result.put("extraData", mergedExtra);
        }
        result.remove("id");
        result.put("name", newName.trim());
        return result;
    }

    /** Retains only source drive mappings that are present and readable on this device. */
    public static String availableDrives(String encodedDrives) {
        if (encodedDrives == null || encodedDrives.isEmpty()) return "";
        StringBuilder available = new StringBuilder();
        try {
            for (String[] drive : Container.drivesIterator(encodedDrives)) {
                if (drive == null || drive.length < 2 || drive[0].isEmpty() || drive[1].isEmpty()) continue;
                File path = com.winlator.cmod.core.ExternalDrives.readableDirectory(new File(drive[1]));
                if (path == null) continue;
                available.append(drive[0]).append(':').append(path.getPath());
            }
        } catch (RuntimeException ignored) {
            return "";
        }
        return available.toString();
    }
}
