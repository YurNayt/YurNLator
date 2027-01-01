package com.winlator.cmod.session;

import java.util.Locale;
import java.util.regex.Pattern;

/** Match the executable, not arbitrary arguments such as a log file containing ".exe". */
final class WineProcessIdentity {
    private static final Pattern INSTALLED = Pattern.compile("contents/(Wine|Proton)/(?![.]{1,2}/)[^/]+/bin/[^/]+");

    private WineProcessIdentity() {}

    static boolean hasProcessList(String[] entries, int self) {
        if (entries == null) return false;
        String pid = Integer.toString(self);
        for (String entry : entries) if (pid.equals(entry)) return true;
        return false;
    }

    static String startTicks(String stat) {
        // Field 22, counting from the state after the parenthesized name.
        int end = stat.lastIndexOf(')');
        if (end < 0 || end + 2 >= stat.length()) return "?";
        String[] fields = stat.substring(end + 2).split(" ", 21);
        return fields.length >= 20 ? fields[19] : "?";
    }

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
        if (wine(name)) {
            if (executable.startsWith(imageRoot + "/")) return true;
            // A previous session may have used a different installed runtime.
            if (imageRoot.endsWith("/imagefs")) {
                String files = imageRoot.substring(0, imageRoot.lastIndexOf('/') + 1);
                if (executable.startsWith(files) && INSTALLED.matcher(executable.substring(files.length())).matches())
                    return true;
            }
        }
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
