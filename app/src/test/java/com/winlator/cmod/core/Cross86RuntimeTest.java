package com.winlator.cmod.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class Cross86RuntimeTest {
    @Test public void acceptsBundledAndCatalogValveLayers() {
        for (String id : new String[]{"proton-11.0-1-arm64ec", "Proton-11.0-2-arm64ec (v16)",
                "Proton-Proton-11.0-2-arm64ec-v16-16", "Wine-Proton-11.0-3-arm64ec-v17-1"}) {
            assertTrue(id, Cross86Runtime.supported(id));
            for (String rev : Cross86Runtime.REVISIONS) {
                String choice = Cross86Runtime.selection(rev);
                assertEquals(choice, Cross86Runtime.effectiveEmulator(choice, id));
            }
        }
        assertEquals("5d259ea1", Cross86Runtime.revision("Cross86"));
    }

    @Test public void acceptsOnlyCanonicalLocalBuildIds() {
        String revision = "local-0123456789abcdef";
        String selection = "Cross86:" + revision;
        assertEquals(selection, Cross86Runtime.selection(revision));
        assertEquals(revision, Cross86Runtime.revision(selection));
        assertEquals(selection, Cross86Runtime.effectiveEmulator(selection, "proton-11.0-1-arm64ec"));
        assertEquals("FEXCore", Cross86Runtime.effectiveEmulator(selection, "proton-9.0-arm64ec"));
        for (String invalid : new String[]{"../" + revision, revision + "/..", "local-0123", "local-0123456789abcdeg"}) {
            assertNull(Cross86Runtime.revision("Cross86:" + invalid));
        }
    }

    @Test public void ignoresOtherFlavorsAndArchitectures() {
        for (String id : new String[]{"Proton-GE-Proton-11.0-9-arm64ec-v16-16",
                "Proton-DroidDeck-Proton-11.0-arm64ec", "proton-cachyos-11.0-arm64ec",
                "proton-11.0-2-x86_64", "proton-10.0-arm64ec", "wine-11.0-arm64ec", null}) {
            assertFalse(Cross86Runtime.supported(id));
            assertEquals("FEXCore", Cross86Runtime.effectiveEmulator("Cross86", id));
            assertEquals("Box64", Cross86Runtime.effectiveEmulator("Box64", id));
        }
    }
}
