package com.winlator.cmod.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ShortcutCommandTest {
    @Test public void copiedRdr2ShortcutDropsDuplicatedPathButRetainsFlags() {
        ShortcutCommand command = ShortcutCommand.parse(
                "\"M:/Red Dead Redemption 2/RDR2.exe\" Dead Redemption 2\\RDR2.exe -vulkan");
        assertEquals("M:/Red Dead Redemption 2/RDR2.exe", command.executable);
        assertEquals("-vulkan", command.arguments);
    }

    @Test public void copiedTlouShortcutDropsDuplicatedPath() {
        ShortcutCommand command = ShortcutCommand.parse(
                "\"M:/The Last of Us Part 2 Remastered/tlou-ii.exe\" Last of Us Part 2 Remastered\\tlou-ii.exe");
        assertEquals("M:/The Last of Us Part 2 Remastered/tlou-ii.exe", command.executable);
        assertEquals("", command.arguments);
    }

    @Test public void unquotedShortcutKeepsSpacesInExecutableAndQuotedArguments() {
        ShortcutCommand command = ShortcutCommand.parse("M:\\Red Dead Redemption 2\\RDR2.exe -profile \"my profile\"");
        assertEquals("M:\\Red Dead Redemption 2\\RDR2.exe", command.executable);
        assertEquals("-profile \"my profile\"", command.arguments);
    }

    @Test public void quotedShortcutPreservesArgumentsThatPointAtOtherPrograms() {
        ShortcutCommand command = ShortcutCommand.parse("\"M:/My Game/launcher.exe\" \"M:/Other/Game.exe\" -fullscreen");
        assertEquals("M:/My Game/launcher.exe", command.executable);
        assertEquals("\"M:/Other/Game.exe\" -fullscreen", command.arguments);
    }
}
