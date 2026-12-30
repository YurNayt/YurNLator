package com.winlator.cmod.core;

import java.util.Map;

public final class EnvironmentManager {
    private EnvironmentManager() {}

    /** Apply overrides directly to one process, without sharing state between Wine and PulseAudio. */
    public static void applyTo(Map<String, String> environment, String[] envp) {
        if (envp == null) return;
        for (String entry : envp) {
            int separator = entry.indexOf('=');
            if (separator > 0) environment.put(entry.substring(0, separator), entry.substring(separator + 1));
        }
    }
}
