package com.winlator.cmod.session;

import com.winlator.cmod.core.EnvVars;
import org.junit.Test;
import java.io.File;
import static org.junit.Assert.*;

public class PanvkMemoryTest {
    @Test public void perSessionAndProcess() {
        EnvVars env = new EnvVars();
        File file = new File("/logs/My Game_2026-12-21_13-00-03.txt");
        assertEquals("/logs/My Game_2026-12-21_13-00-03.panvk-system.log",
                PanvkMemory.configure(env, file).getPath());
        assertEquals("/logs/My Game_2026-12-21_13-00-03.panvk-%p.log", env.get("PANVK_MEM_LOG"));
        assertEquals("1000", env.get("PANVK_MEM_LOG_MS"));
        assertEquals("mem", env.get("PANVK_DEBUG"));
        assertFalse(env.has("PANVK_KBASE_COHERENT_POOLS"));
    }

    @Test public void keepsManualOptionsAndDoesNotDuplicate() {
        EnvVars env = new EnvVars("PANVK_DEBUG=trace PANVK_MEM_LOG_MS=250");
        File file = new File("/logs/test.txt");
        PanvkMemory.configure(env, file);
        PanvkMemory.configure(env, file);
        assertEquals("trace,mem", env.get("PANVK_DEBUG"));
        assertEquals("250", env.get("PANVK_MEM_LOG_MS"));
    }

    @Test public void rejectsAmbiguousPath() {
        EnvVars env = new EnvVars();
        assertNull(PanvkMemory.configure(env, null));
        assertNull(PanvkMemory.configure(env, new File("/logs/%p/game.txt")));
        assertTrue(env.isEmpty());
    }
}
