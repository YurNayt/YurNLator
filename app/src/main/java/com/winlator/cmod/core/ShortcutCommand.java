package com.winlator.cmod.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The executable and argument text from the Wine part of a desktop entry. */
public final class ShortcutCommand {
    private static final Pattern END = Pattern.compile("\\.(exe|bat|cmd|msi|lnk)(?=\\s|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SPACE = Pattern.compile("\\s");

    public final String executable;
    public final String arguments;

    private ShortcutCommand(String executable, String arguments) {
        this.executable = executable;
        this.arguments = arguments;
    }

    public static ShortcutCommand parse(String command) {
        String text = command == null ? "" : command.trim();
        if (text.startsWith("\"")) {
            int close = text.indexOf('"', 1);
            if (close < 0) return new ShortcutCommand("", "");
            String executable = text.substring(1, close);
            return new ShortcutCommand(executable, removeDuplicatedPath(executable, text.substring(close + 1).trim()));
        }
        Matcher end = END.matcher(text);
        if (!end.find()) return new ShortcutCommand(text, "");
        return new ShortcutCommand(text.substring(0, end.end()), text.substring(end.end()).trim());
    }

    /**
     * Older clones copied an unquoted command's tail starting at the first space in its path.
     * Remove that tail only when it exactly matches the corresponding suffix of the new path.
     */
    private static String removeDuplicatedPath(String executable, String arguments) {
        String decoded = normalizeLegacyPath(executable);
        Matcher space = SPACE.matcher(decoded);
        if (!space.find()) return arguments;
        String suffix = decoded.substring(space.end());
        Matcher end = END.matcher(arguments);
        while (end.find()) {
            if (normalizeLegacyPath(arguments.substring(0, end.end())).equalsIgnoreCase(suffix)) {
                return arguments.substring(end.end()).trim();
            }
        }
        return arguments;
    }

    private static String normalizeLegacyPath(String text) {
        return text.replaceAll("\\\\+ ", " ").replace('\\', '/').replaceAll("/+", "/");
    }
}
