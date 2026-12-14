package com.winlator.cmod.contentdialog;

import org.junit.Test;
import static org.junit.Assert.*;

public class LogSummaryTest {
    @Test public void keepsUnknownErrorsAndGroupsByLibrary() {
        String input = "42:fixme:noise\n00ab:err:module:import_dll A.dll not found\n"
                + "00ac:err:module:import_dll A.dll not found\n00ac:err:module:import_dll B.dll not found\n"
                + "1234:err:foo:unknown";
        java.util.Map<String, Integer> rows = LogSummary.group(input);
        assertEquals(3, rows.size());
        assertEquals(Integer.valueOf(2), rows.get("err:module:import_dll A.dll not found"));
        assertTrue(rows.keySet().stream().allMatch(line -> LogSummary.classify(line) != null));
    }
    @Test public void distinguishesDriverFromMemory() {
        assertEquals(LogSummary.Issue.DRIVER, LogSummary.classify("VK_ERROR_DEVICE_LOST"));
        assertEquals(LogSummary.Issue.VRAM, LogSummary.classify("VK_ERROR_OUT_OF_DEVICE_MEMORY"));
        assertEquals(LogSummary.Issue.RAM, LogSummary.classify("VK_ERROR_OUT_OF_HOST_MEMORY"));
        assertNull(LogSummary.classify("info: 0 errors"));
    }
}
