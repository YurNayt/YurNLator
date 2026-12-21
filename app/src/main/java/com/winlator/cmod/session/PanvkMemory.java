package com.winlator.cmod.session;

import com.winlator.cmod.core.EnvVars;

import java.io.File;
import java.util.Arrays;

/** Private to one launch. Mesa replaces %p with the Android PID, not the Wine PID. */
public final class PanvkMemory {
    public static final String SETTING = "YDC_PANVK_MEMORY";

    private PanvkMemory() {}

    public static File configure(EnvVars env, File log) {
        if (log == null || log.getAbsolutePath().contains("%p")) return null;
        String base = log.getAbsolutePath().replaceFirst("[.]txt$", "");
        String debug = env.get("PANVK_DEBUG");
        if (!Arrays.asList(debug.split("[, ]+")).contains("mem"))
            env.put("PANVK_DEBUG", debug.isEmpty() ? "mem" : debug + ",mem");
        if (!env.has("PANVK_MEM_LOG_MS")) env.put("PANVK_MEM_LOG_MS", "1000");
        env.put("PANVK_MEM_LOG", base + ".panvk-%p.log");
        return new File(base + ".panvk-system.log");
    }
}
