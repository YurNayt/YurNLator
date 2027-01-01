package com.winlator.cmod.session;

/** Saved "0" includes an intentional choice of the system driver. Missing is a legacy profile. */
public final class RendererPolicy {
    private RendererPolicy() {}

    public static boolean follows(String flag, String saved, String vulkan) {
        if ("0".equals(flag)) return false;
        return "1".equals(flag) || saved == null || saved.isEmpty()
                || "system".equalsIgnoreCase(saved) || saved.equalsIgnoreCase(vulkan);
    }

    public static String select(boolean follow, String saved, String vulkan) {
        if (!follow) return saved;
        return vulkan == null || vulkan.isEmpty() || "system".equalsIgnoreCase(vulkan) ? "system" : vulkan;
    }

    static boolean rdr2(String executable, String verifiedReplacement) {
        return "RDR2.exe".equalsIgnoreCase(executable) || "Launcher.exe".equalsIgnoreCase(verifiedReplacement);
    }
}
