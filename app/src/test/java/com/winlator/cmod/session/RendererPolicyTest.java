package com.winlator.cmod.session;

import org.junit.Test;
import static org.junit.Assert.*;

public class RendererPolicyTest {
    @Test public void legacyProfilesFollowUntilASeparateDriverWasChosen() {
        assertTrue(RendererPolicy.follows("", "system", "Turnip A"));
        assertTrue(RendererPolicy.follows(null, "turnip a", "Turnip A"));
        assertFalse(RendererPolicy.follows("", "Turnip B", "Turnip A"));
    }

    @Test public void autoUsesResolvedVulkanDriverDespiteStaleSavedValue() {
        assertTrue(RendererPolicy.follows("1", "Turnip A", "Turnip B"));
        assertEquals("Turnip B", RendererPolicy.select(true, "Turnip A", "Turnip B"));
        assertEquals("system", RendererPolicy.select(true, "Turnip A", "System"));
    }

    @Test public void manualChoiceSurvivesAChangeOfVulkanDriver() {
        for (String id : new String[] {"system", "Turnip A"}) {
            boolean follow = RendererPolicy.follows("0", id, "Turnip B");
            assertFalse(follow);
            assertEquals(id, RendererPolicy.select(follow, id, "Turnip B"));
        }
    }

    @Test public void genericLauncherDoesNotActivateRdr2ColorFix() {
        assertTrue(RendererPolicy.rdr2("rdr2.exe", null));
        assertTrue(RendererPolicy.rdr2("Launcher.exe", "Launcher.exe"));
        assertFalse(RendererPolicy.rdr2("Launcher.exe", null));
        assertFalse(RendererPolicy.rdr2("TombRaider.exe", null));
    }
}
