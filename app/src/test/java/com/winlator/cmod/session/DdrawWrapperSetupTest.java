package com.winlator.cmod.session;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class DdrawWrapperSetupTest {
    @Test public void lowercaseNoneRestoresOriginalWithoutRequestingArchive() {
        final int[] restored = {0};
        final List<String> archives = new ArrayList<>();
        boolean result = DdrawWrapperSetup.apply("none", new DdrawWrapperSetup.Actions() {
            @Override public boolean restoreOriginal() { restored[0]++; return true; }
            @Override public boolean applyD7vk() { fail("D7VK must not be used for none"); return false; }
            @Override public boolean extract(String archive) { archives.add(archive); return true; }
        });
        assertTrue(result);
        assertEquals(1, restored[0]);
        assertTrue(archives.isEmpty());
        assertNull(DdrawWrapperSetup.archiveFor("none"));
    }

    @Test public void noneRestorationFailureIsReturnedAsFailure() {
        assertFalse(DdrawWrapperSetup.apply("NoNe", new DdrawWrapperSetup.Actions() {
            @Override public boolean restoreOriginal() { return false; }
            @Override public boolean applyD7vk() { return false; }
            @Override public boolean extract(String archive) { fail("No archive should be requested"); return false; }
        }));
    }

    @Test public void otherDdrawWrappersKeepTheirExistingRoutes() {
        final List<String> archives = new ArrayList<>();
        assertTrue(DdrawWrapperSetup.apply("CNC-DDRAW", actions(archives)));
        assertTrue(DdrawWrapperSetup.apply("dd7to9", actions(archives)));
        final int[] d7vk = {0};
        assertTrue(DdrawWrapperSetup.apply("D7VK", new DdrawWrapperSetup.Actions() {
            @Override public boolean restoreOriginal() { return false; }
            @Override public boolean applyD7vk() { d7vk[0]++; return true; }
            @Override public boolean extract(String archive) { fail("D7VK uses its dedicated installer"); return false; }
        }));
        assertEquals(java.util.Arrays.asList("ddrawrapper/cnc-ddraw.tzst", "ddrawrapper/dd7to9.tzst"), archives);
        assertEquals(1, d7vk[0]);
    }

    private static DdrawWrapperSetup.Actions actions(List<String> archives) {
        return new DdrawWrapperSetup.Actions() {
            @Override public boolean restoreOriginal() { return false; }
            @Override public boolean applyD7vk() { return false; }
            @Override public boolean extract(String archive) { archives.add(archive); return true; }
        };
    }
}
