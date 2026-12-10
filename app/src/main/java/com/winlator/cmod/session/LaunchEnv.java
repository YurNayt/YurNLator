package com.winlator.cmod.session;

import android.content.SharedPreferences;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.ShortcutCommand;
import com.winlator.cmod.core.StringUtils;

/**
 * YurNLator base, part 6: what a launch runs and with which environment, in the order the game
 * screen applied it:
 *  1. [base]: locale, prefix, WINEDEBUG (from Settings › Debug);
 *  2. [user]: the container's variables, then the game's on top;
 *  3. (the OpenGL driver's, in the game screen);
 *  4. [defaults]: CPU topology, esync, fast yield, codecs, only where the user set nothing;
 *  5. one-off overrides (e.g. the bundle finder), then the audio server's.
 * [startCommand] is what Wine runs: the game through winhandler.exe, or the file manager.
 */
public final class LaunchEnv {
    public static final String DEFAULT_DEBUG_CHANNELS = "warn,err,fixme";

    private LaunchEnv() {}

    public static void base(EnvVars env, SharedPreferences prefs, String lcAll, String wineprefix) {
        env.put("LC_ALL", lcAll);
        env.put("WINEPREFIX", wineprefix);
        boolean debug = prefs.getBoolean("enable_wine_debug", false);
        String channels = prefs.getString("wine_debug_channels", DEFAULT_DEBUG_CHANNELS);
        env.put("WINEDEBUG", debug && channels != null && !channels.isEmpty() ? "+" + channels.replace(",", ",+") : "-all");
    }

    public static void user(EnvVars env, Container container, Shortcut shortcut) {
        env.putAll(container.getEnvVars());
        if (shortcut != null) env.putAll(shortcut.getExtra("envVars"));
    }

    public static void defaults(EnvVars env, Container container, Shortcut shortcut, String cpuTopology) {
        if (cpuTopology != null && !cpuTopology.isEmpty()) env.put("WINE_CPU_TOPOLOGY", cpuTopology);
        if (!env.has("WINEESYNC")) env.put("WINEESYNC", "1");
        MediaDecoder.applyEnv(env, container, shortcut);
        if (!env.has("WINE_FAST_YIELD")) env.put("WINE_FAST_YIELD", "1");
    }

    /** "wine explorer /desktop=shell,WxH <start command>". */
    public static String guestExecutable(Object screenInfo, String startCommand) {
        return "wine explorer /desktop=shell," + screenInfo + " " + startCommand;
    }

    /** A normal shortcut must have a path with a directory; otherwise dirname() cannot build /dir. */
    public static boolean hasValidExecutablePath(Shortcut shortcut) {
        if (shortcut == null) return true;
        String executable = ShortcutCommand.parse(shortcut.path).executable;
        if (executable.isEmpty()) return false;
        // .lnk is passed directly to Wine and does not use dirname().
        if (executable.toLowerCase(java.util.Locale.ROOT).endsWith(".lnk")) return true;
        boolean absolute = executable.startsWith("/") || executable.startsWith("\\\\")
                || executable.matches("^[A-Za-z]:[/\\\\].*");
        if (!absolute) return false;
        int separator = Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\'));
        return separator >= 0 && separator < executable.length() - 1;
    }

    /**
     * The game through winhandler.exe (/dir = its folder, quoted name, launch arguments), or the
     * file manager when there is no game. [overrides] may carry EXTRA_EXEC_ARGS (taken out here).
     */
    public static String startCommand(Shortcut shortcut, EnvVars overrides) {
        return startCommand(shortcut, overrides, null);
    }

    static String startCommand(Shortcut shortcut, EnvVars overrides, String replacementExe) {
        String args = "";
        if (shortcut != null) {
            if (!hasValidExecutablePath(shortcut)) {
                throw new IllegalArgumentException("Shortcut has no valid executable path: " + shortcut.file);
            }
            ShortcutCommand command = ShortcutCommand.parse(shortcut.path);
            String executable = command.executable;
            String savedArgs = shortcut.getExtra("execArgs").trim();
            String execArgs = (command.arguments.isEmpty() ? "" : " " + command.arguments)
                    + (savedArgs.isEmpty() ? "" : " " + savedArgs);
            if (executable.toLowerCase(java.util.Locale.ROOT).endsWith(".lnk")) {
                args += "\"" + executable + "\"" + execArgs;
            } else {
                int separator = Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\'));
                boolean root = separator == 0 || (separator == 2 && executable.charAt(1) == ':');
                String exeDir = executable.substring(0, root ? separator + 1 : separator);
                String filename = executable.substring(separator + 1);
                args += "/dir " + StringUtils.escapeDOSPath(exeDir) + " \""
                        + (replacementExe == null ? filename : replacementExe) + "\"" + execArgs;
            }
        } else if (overrides.has("EXTRA_EXEC_ARGS")) {
            args += " " + overrides.get("EXTRA_EXEC_ARGS");
            overrides.remove("EXTRA_EXEC_ARGS");
        } else {
            args += "\"wfm.exe\"";
        }
        return "winhandler.exe " + args;
    }
}
