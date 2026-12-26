package com.winlator.cmod.session;

import com.winlator.cmod.core.EnvVars;

public final class WinePrefixUpdate {
    private WinePrefixUpdate() {}

    public static boolean needed(long modifiedSeconds, String stamp) {
        String value = stamp == null ? "" : stamp.trim();
        if (value.startsWith("disable")) return false;
        int n = 0;
        while (n < value.length() && Character.isDigit(value.charAt(n))) n++;
        if (n == 0) return true;
        try { return Long.parseLong(value.substring(0, n)) != modifiedSeconds; }
        catch (NumberFormatException invalid) { return true; }
    }

    /** Wine Mono suppression belongs to the preparation process only, never the game. */
    public static EnvVars environment(EnvVars guest, boolean wayland) {
        EnvVars env = new EnvVars();
        env.putAll(guest);
        if (wayland) {
            env.remove("WAYLAND_DISPLAY");
            env.remove("XDG_RUNTIME_DIR");
            env.remove("DISPLAY");
        }
        String overrides = env.get("WINEDLLOVERRIDES");
        env.put("WINEDLLOVERRIDES", (overrides.isEmpty() ? "" : overrides + ";") + "mscoree=d");
        return env;
    }
}
