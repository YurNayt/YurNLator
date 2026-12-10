package com.winlator.cmod.session;

import java.util.Locale;

/** Routes a DDraw wrapper choice without confusing the case-insensitive "none" sentinel with an archive. */
final class DdrawWrapperSetup {
    interface Actions {
        boolean restoreOriginal();
        boolean applyD7vk();
        boolean extract(String archive);
    }

    private DdrawWrapperSetup() {}

    static boolean isNone(String identifier) {
        return identifier == null || identifier.trim().isEmpty()
                || "none".equalsIgnoreCase(identifier.trim());
    }

    static boolean isD7vk(String identifier) {
        return "d7vk".equalsIgnoreCase(identifier != null ? identifier.trim() : "");
    }

    static String archiveFor(String identifier) {
        if (isNone(identifier) || isD7vk(identifier)) return null;
        return "ddrawrapper/" + identifier.trim().toLowerCase(Locale.ENGLISH) + ".tzst";
    }

    static boolean apply(String identifier, Actions actions) {
        if (isNone(identifier)) return actions.restoreOriginal();
        if (isD7vk(identifier)) return actions.applyD7vk();
        String archive = archiveFor(identifier);
        return archive != null && actions.extract(archive);
    }
}
