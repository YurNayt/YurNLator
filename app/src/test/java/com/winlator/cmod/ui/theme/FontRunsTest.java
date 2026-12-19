package com.winlator.cmod.ui.theme;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class FontRunsTest {
    private static String ranges(String text, boolean digits, boolean symbols) {
        StringBuilder result = new StringBuilder();
        FontRuns.secondary(text, digits, symbols, (start, end) ->
                result.append('[').append(text, start, end).append(']'));
        return result.toString();
    }

    @Test public void assignsDigitsAndSymbolsIndependently() {
        String text = "Яa1!Ё2?Z";
        assertEquals("[a][Z]", ranges(text, false, false));
        assertEquals("[a1][2][Z]", ranges(text, true, false));
        assertEquals("[a][!][?Z]", ranges(text, false, true));
        assertEquals("[a1!][2?Z]", ranges(text, true, true));
    }

    @Test public void keepsAccentsWithBaseLetters() {
        assertEquals("[A\u0301][é]", ranges("A\u0301Я\u0301é漢", false, true));
        assertEquals("", ranges("Привет мир", true, true));
    }

    @Test public void keepsJoinedEmojiAndSurrogatePairsIntact() {
        String text = "А👩🏽‍💻B";
        assertEquals("[👩🏽‍💻B]", ranges(text, false, true));
        assertEquals("[B]", ranges(text, false, false));
    }
}
