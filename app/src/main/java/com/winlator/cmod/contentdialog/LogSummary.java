package com.winlator.cmod.contentdialog;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** On-demand, local analysis of a bounded snapshot. Original lines stay in LogView. */
public final class LogSummary {
    public enum Issue { DRIVER, VRAM, RAM, DLL, ARCH, ACCESS, STORAGE, CRASH, VULKAN, FILE, OTHER }

    static Issue classify(String line) {
        String s = line.toLowerCase(Locale.ROOT);
        if (s.contains("vk_error_device_lost") || s.contains("dxgi_error_device_removed") ||
                s.contains("dxgi_error_device_hung")) return Issue.DRIVER;
        if (s.contains("vk_error_out_of_device_memory")) return Issue.VRAM;
        if (s.contains("out of memory") || s.contains("outofmemoryerror") ||
                s.contains("vk_error_out_of_host_memory") || s.contains("cannot allocate memory")) return Issue.RAM;
        if (s.contains("no space left on device") || s.contains("enospc")) return Issue.STORAGE;
        if (s.contains("permission denied") || s.contains("access is denied") || s.contains("eacces")) return Issue.ACCESS;
        if (s.contains("c000007b") || s.contains("wrong elf class") || s.contains("bad exe format")) return Issue.ARCH;
        if (s.contains("c0000135") || s.contains("import_dll") && s.contains("not found") ||
                s.contains(".dll") && (s.contains("failed to load") || s.contains("could not load"))) return Issue.DLL;
        if (s.contains("unhandled exception") || s.contains("segmentation fault") || s.contains("fatal signal") ||
                s.contains("unhandled page fault") || s.contains("fatal exception")) return Issue.CRASH;
        if (s.contains("vk_error_") || s.contains("failed to create vulkan") || s.contains("no adapters found")) return Issue.VULKAN;
        if (s.contains("no such file or directory") || s.contains("file not found")) return Issue.FILE;
        if (s.startsWith("err:") || s.contains(":err:") || s.contains("error:") || s.contains("[error]") || s.contains("fatal:")) return Issue.OTHER;
        return null;
    }

    static Map<String, Integer> group(String snapshot) {
        Map<String, Integer> rows = new LinkedHashMap<>();
        for (String line : snapshot.split("\n")) {
            String text = line.trim();
            Issue issue = classify(text);
            if (issue == null) continue;
            String key = text.replaceFirst("^(?:[0-9a-fA-F]{4,8}:){1,2}", "");
            if (classify(key) != issue) key = text;
            if (rows.size() < 24 || rows.containsKey(key)) rows.merge(key, 1, Integer::sum);
        }
        return rows;
    }
}
