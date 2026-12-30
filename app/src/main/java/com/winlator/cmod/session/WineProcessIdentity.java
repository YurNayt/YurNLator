package com.winlator.cmod.session;

import java.util.Locale;

/** Match the executable, not arbitrary arguments such as a log file containing ".exe". */
final class WineProcessIdentity {
    private WineProcessIdentity() {}

    // /proc/PID/stat keeps the comm of a zombie until its parent reaps it.
    // The name can contain spaces and parentheses, so use the last closing delimiter.
    static String liveName(String stat) {
        int start = stat.indexOf('(');
        int end = stat.lastIndexOf(')');
        if (start < 0 || end <= start || end + 2 >= stat.length()) return "";
        char state = stat.charAt(end + 2);
        if (state == 'Z' || state == 'X' || state == 'x') return "";
        return stat.substring(start + 1, end);
    }

    static boolean matches(String executable, String argv0, String argv1, String imageRoot) {
        // Android exposes both spellings of the primary user's private data directory.
        executable = normalize(executable);
        imageRoot = normalize(imageRoot);
        String name = executable.substring(executable.lastIndexOf('/') + 1);
        if (executable.startsWith(imageRoot + "/") && wine(name)) return true;
        // Wine changes argv[0] to the Windows executable. Some Android builds hide /proc/PID/exe.
        if (!executable.isEmpty() && !executable.startsWith(imageRoot + "/")
                && !executable.equals("/system/bin/linker64")
                && !executable.equals("/apex/com.android.runtime/bin/linker64")) return false;
        String command = argv0.substring(Math.max(argv0.lastIndexOf('/'), argv0.lastIndexOf('\\')) + 1)
                .toLowerCase(Locale.ROOT);
        if (command.equals("box64")) {
            String program = argv1.substring(argv1.lastIndexOf('/') + 1);
            return wine(program) || program.toLowerCase(Locale.ROOT).endsWith(".exe");
        }
        return wine(command) || command.endsWith(".exe");
    }

    private static String normalize(String path) {
        return path.startsWith("/data/data/") ? "/data/user/0/" + path.substring("/data/data/".length()) : path;
    }

    private static boolean wine(String name) {
        return name.equals("wine") || name.equals("wine64") || name.equals("wineserver")
                || name.equals("wineserver64") || name.equals("wine-preloader") || name.equals("wine64-preloader");
    }
}
