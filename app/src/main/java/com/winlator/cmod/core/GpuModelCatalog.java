package com.winlator.cmod.core;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GpuModelCatalog {
    public static final String DEVICE = "Device";

    private GpuModelCatalog() {}

    public static Map<String, List<String>> load(Context context) {
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        groups.put("Nvidia", new LinkedHashSet<>());
        groups.put("AMD", new LinkedHashSet<>());
        groups.put("Intel", new LinkedHashSet<>());
        String catalog = FileUtils.readString(context, "gpu_cards.json");
        if (catalog != null) {
            try {
                JSONArray cards = new JSONArray(catalog);
                for (int i = 0; i < cards.length(); i++) {
                    JSONObject card = cards.optJSONObject(i);
                    if (card == null) continue;
                    String name = card.optString("name");
                    if (name.trim().isEmpty()) continue;
                    switch (card.optInt("vendorID")) {
                        case 0x10de: groups.get("Nvidia").add(name); break;
                        case 0x1002: groups.get("AMD").add(name); break;
                        case 0x8086: groups.get("Intel").add(name); break;
                    }
                }
            } catch (JSONException ignored) {
            }
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        groups.forEach((vendor, models) -> result.put(vendor, new ArrayList<>(models)));
        return result;
    }
}
