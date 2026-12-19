package com.winlator.cmod.ui.theme;

/** UTF-16 ranges for both Compose and Android spans. Unassigned scripts use the primary font. */
final class FontRuns {
    interface Range {
        void add(int start, int end);
    }

    static void secondary(CharSequence text, boolean digits, boolean symbols, Range range) {
        int start = -1;
        boolean joined = false;
        for (int i = 0; i < text.length();) {
            int cp = Character.codePointAt(text, i);
            int type = Character.getType(cp);
            boolean second;
            if (joined || type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK || type == Character.FORMAT
                    || (cp >= 0x1F3FB && cp <= 0x1F3FF) || Character.isWhitespace(cp)) {
                second = start >= 0;
            } else if (Character.isDigit(cp)) {
                second = digits;
            } else if (Character.isLetter(cp)) {
                second = Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN;
            } else {
                second = symbols;
            }
            if (second && start < 0) start = i;
            if (!second && start >= 0) {
                range.add(start, i);
                start = -1;
            }
            joined = cp == 0x200D;
            i += Character.charCount(cp);
        }
        if (start >= 0) range.add(start, text.length());
    }

    private FontRuns() {}
}
