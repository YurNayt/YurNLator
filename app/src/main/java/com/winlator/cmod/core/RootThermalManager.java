// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Winlator NeuralScale v6 by michaelisomer-cyber.
package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;

import java.io.File;
import java.util.Locale;

/**
 * Configuration, root verification, and self-calibrated cliff persistence for Winlator's
 * universal RAM-only Root Thermal & Power Balancer.
 *
 * SAFETY CONTRACT (Locked-Bootloader Safe / Zero Brick Risk):
 *  - Only writes to volatile kernel RAM nodes under /sys/ and /proc/sys/walt/.
 *  - NEVER mounts partitions R/W, NEVER writes /system, /vendor, /odm, /boot, /dtbo,
 *    /dev/block, /persist, or persist.* properties.
 *  - Always stays OFF unless the user explicitly confirms root AND `su` verifies uid=0.
 *  - Restores all original sysfs values on game exit; reboot resets 100% automatically.
 */
public final class RootThermalManager {

    private static final String PREFS_NAME = "winlator_root_thermal_cal";
    private static final String KEY_CAL_VERSION = "cal_version";
    private static final int CURRENT_CAL_VERSION = 2;
    private static final String KEY_DEBUG_LOG_ENABLED = "debug_log_enabled";
    private static final String KEY_LEARNED_CPU_CLIFF = "learned_cpu_cliff_c";
    private static final String KEY_LEARNED_GPU_CLIFF = "learned_gpu_cliff_c";
    private static final String KEY_LEARNED_BATT_CLIFF = "learned_batt_cliff_c";

    public static final String MODE_INHERIT  = "inherit";
    public static final String MODE_OFF      = "off";
    public static final String MODE_BALANCED = "balanced";
    public static final String MODE_MAX      = "max";
    public static final String MODE_COOL     = "cool";

    public static final String EXTRA_MODE        = "rootThermalMode";
    public static final String EXTRA_ANTI_STICKY = "rootThermalAntiSticky";
    public static final String EXTRA_WALT_PRIME  = "rootThermalWaltPrime";
    public static final String EXTRA_BYPASS_CHG  = "rootThermalBypassChg";
    public static final String EXTRA_CPU_TARGET  = "rootThermalCpuTarget";
    public static final String EXTRA_BATT_TARGET = "rootThermalBattTarget";

    public static final int CPU_TARGET_SLIDER_MIN_C = 80;
    public static final int CPU_TARGET_SLIDER_MAX_C = 110;
    public static final int BATT_TARGET_SLIDER_MIN_C = 38;
    public static final int BATT_TARGET_SLIDER_MAX_C = 45;

    public static final int MIN_MANUAL_CPU_TARGET_C = 78;
    private static final int DEFAULT_CPU_EMERGENCY_C = 99;
    private static final float DEFAULT_BATT_EMERGENCY_C = 44.8f;

    public static int effectiveManualCpuTarget(int requested) {
        return requested >= MIN_MANUAL_CPU_TARGET_C && requested <= CPU_TARGET_SLIDER_MAX_C ? requested : 0;
    }

    public static int effectiveManualBattTarget(int requested) {
        return requested >= BATT_TARGET_SLIDER_MIN_C && requested <= BATT_TARGET_SLIDER_MAX_C ? requested : 0;
    }

    // Keep the original emergency margins above the highest manual targets.
    public static int cpuEmergencyLimit(int requested) {
        return Math.max(DEFAULT_CPU_EMERGENCY_C, effectiveManualCpuTarget(requested) + 1);
    }

    public static float battEmergencyLimit(int requested) {
        return Math.max(DEFAULT_BATT_EMERGENCY_C, effectiveManualBattTarget(requested) + 0.8f);
    }

    public static final class Config {
        public final String mode; // off, balanced, max, cool
        public final boolean antiSticky;
        public final boolean waltPrime;
        public final boolean bypassCharging;
        public final int manualCpuTargetC;  // 0 = auto (preset / learned cliff - 3C)
        public final int manualBattTargetC; // 0 = preset default

        public Config(String mode, boolean antiSticky, boolean waltPrime,
                      boolean bypassCharging, int manualCpuTargetC, int manualBattTargetC) {
            this.mode = normalizeMode(mode, false);
            this.antiSticky = antiSticky;
            this.waltPrime = waltPrime;
            this.bypassCharging = bypassCharging;
            this.manualCpuTargetC = manualCpuTargetC;
            this.manualBattTargetC = manualBattTargetC;
        }

        public boolean isEnabled() {
            return !MODE_OFF.equals(mode);
        }

        public int defaultCpuTargetC() {
            switch (mode) {
                case MODE_MAX:  return 97;
                case MODE_COOL: return 86;
                default:        return 95;
            }
        }

        public int defaultGpuTargetC() {
            switch (mode) {
                case MODE_MAX:  return 95;
                case MODE_COOL: return 82;
                default:        return 93;
            }
        }

        public float defaultBattTargetC() {
            switch (mode) {
                case MODE_MAX:  return 44.0f;
                case MODE_COOL: return 39.5f;
                default:        return 43.0f;
            }
        }
    }

    public static final class Calibration {
        public final int cpuCliffC;
        public final int gpuCliffC;
        public final float battCliffC;

        public Calibration(int cpuCliffC, int gpuCliffC, float battCliffC) {
            this.cpuCliffC = cpuCliffC;
            this.gpuCliffC = gpuCliffC;
            this.battCliffC = battCliffC;
        }
    }

    private RootThermalManager() {}

    public static String normalizeMode(String raw, boolean allowInherit) {
        if (raw == null) return allowInherit ? MODE_INHERIT : MODE_OFF;
        String s = raw.trim().toLowerCase(Locale.ENGLISH);
        switch (s) {
            case MODE_BALANCED:
            case MODE_MAX:
            case MODE_COOL:
            case MODE_OFF:
                return s;
            case MODE_INHERIT:
                return allowInherit ? MODE_INHERIT : MODE_OFF;
            default:
                return allowInherit ? MODE_INHERIT : MODE_OFF;
        }
    }

    public static String modeDisplayName(String mode) {
        String m = normalizeMode(mode, true);
        switch (m) {
            case MODE_BALANCED: return "Smart Balanced";
            case MODE_MAX:      return "Max Performance";
            case MODE_COOL:     return "Cool & Quiet";
            case MODE_INHERIT:  return "Use Container Setting";
            default:            return "Off";
        }
    }

    public static String getDefaultModeForDevice(Context context) {
        return MODE_OFF;
    }

    public static String resolveContainerMode(Context context, Container container) {
        if (container != null) {
            String raw = container.getExtra(EXTRA_MODE, null);
            if (raw != null && !raw.trim().isEmpty()) {
                return normalizeMode(raw, false);
            }
        }
        return getDefaultModeForDevice(context);
    }

    private static boolean resolveBoolFlag(Container container, Shortcut shortcut, String key, boolean defVal) {
        if (shortcut != null) {
            String sv = shortcut.getExtra(key, null);
            if (sv != null && !sv.isEmpty()) {
                return "1".equals(sv) || "true".equalsIgnoreCase(sv);
            }
        }
        if (container != null) {
            String cv = container.getExtra(key, null);
            if (cv != null && !cv.isEmpty()) {
                return "1".equals(cv) || "true".equalsIgnoreCase(cv);
            }
        }
        return defVal;
    }

    private static int resolveIntFlag(Container container, Shortcut shortcut, String key, int defVal) {
        String raw = null;
        if (shortcut != null) {
            String sv = shortcut.getExtra(key, null);
            if (sv != null && !sv.isEmpty()) raw = sv;
        }
        if (raw == null && container != null) {
            String cv = container.getExtra(key, null);
            if (cv != null && !cv.isEmpty()) raw = cv;
        }
        if (raw != null) {
            try {
                return Integer.parseInt(raw.trim());
            } catch (NumberFormatException ignored) {}
        }
        return defVal;
    }

    public static Config resolveConfig(Container container, Shortcut shortcut) {
        return resolveConfig(null, container, shortcut);
    }

    public static Config resolveConfig(Context context, Container container, Shortcut shortcut) {
        String mode = getDefaultModeForDevice(context);
        if (shortcut != null) {
            String sm = shortcut.getExtra(EXTRA_MODE, null);
            if (sm != null && !sm.isEmpty() && !MODE_INHERIT.equalsIgnoreCase(sm.trim())) {
                mode = normalizeMode(sm, false);
            } else if (container != null) {
                mode = resolveContainerMode(context, container);
            }
        } else if (container != null) {
            mode = resolveContainerMode(context, container);
        }

        return new Config(
                mode,
                resolveBoolFlag(container, shortcut, EXTRA_ANTI_STICKY, true),
                resolveBoolFlag(container, shortcut, EXTRA_WALT_PRIME, true),
                resolveBoolFlag(container, shortcut, EXTRA_BYPASS_CHG, false),
                resolveIntFlag(container, shortcut, EXTRA_CPU_TARGET, 0),
                resolveIntFlag(container, shortcut, EXTRA_BATT_TARGET, 0)
        );
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isDebugLogEnabled(Context context) {
        if (context == null) return false;
        return prefs(context).getBoolean(KEY_DEBUG_LOG_ENABLED, false);
    }

    public static void setDebugLogEnabled(Context context, boolean enabled) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_DEBUG_LOG_ENABLED, enabled).apply();
        if (!enabled) {
            deleteSessionLog(context);
        }
    }

    public static void deleteSessionLog(Context context) {
        if (context == null) return;
        try {
            File extDir = context.getExternalFilesDir(null);
            if (extDir != null) {
                File f = new File(extDir, "root_thermal_session.log");
                if (f.exists()) f.delete();
            }
            File intDir = context.getFilesDir();
            if (intDir != null) {
                File f = new File(intDir, "root_thermal_session.log");
                if (f.exists()) f.delete();
            }
        } catch (Throwable ignored) {}
    }

    public static Calibration readCalibration(Context context) {
        if (context == null) return new Calibration(0, 0, 0f);
        SharedPreferences sp = prefs(context);
        if (sp.getInt(KEY_CAL_VERSION, 1) < CURRENT_CAL_VERSION) {
            sp.edit()
                    .putInt(KEY_CAL_VERSION, CURRENT_CAL_VERSION)
                    .remove(KEY_LEARNED_CPU_CLIFF)
                    .remove(KEY_LEARNED_GPU_CLIFF)
                    .remove(KEY_LEARNED_BATT_CLIFF)
                    .apply();
            return new Calibration(0, 0, 0f);
        }
        return new Calibration(
                sp.getInt(KEY_LEARNED_CPU_CLIFF, 0),
                sp.getInt(KEY_LEARNED_GPU_CLIFF, 0),
                sp.getFloat(KEY_LEARNED_BATT_CLIFF, 0f)
        );
    }

    public static void saveLearnedCpuCliff(Context context, int cliffC) {
        if (context == null || cliffC < 86 || cliffC > 103) return;
        prefs(context).edit()
                .putInt(KEY_CAL_VERSION, CURRENT_CAL_VERSION)
                .putInt(KEY_LEARNED_CPU_CLIFF, cliffC)
                .apply();
    }

    public static void saveLearnedGpuCliff(Context context, int cliffC) {
        if (context == null || cliffC < 80 || cliffC > 98) return;
        prefs(context).edit()
                .putInt(KEY_CAL_VERSION, CURRENT_CAL_VERSION)
                .putInt(KEY_LEARNED_GPU_CLIFF, cliffC)
                .apply();
    }

    public static void saveLearnedBattCliff(Context context, float cliffC) {
        if (context == null || cliffC < 40.0f || cliffC > 46.0f) return;
        prefs(context).edit()
                .putInt(KEY_CAL_VERSION, CURRENT_CAL_VERSION)
                .putFloat(KEY_LEARNED_BATT_CLIFF, cliffC)
                .apply();
    }

    public static void resetCalibration(Context context) {
        if (context == null) return;
        prefs(context).edit()
                .remove(KEY_LEARNED_CPU_CLIFF)
                .remove(KEY_LEARNED_GPU_CLIFF)
                .remove(KEY_LEARNED_BATT_CLIFF)
                .apply();
    }
}
