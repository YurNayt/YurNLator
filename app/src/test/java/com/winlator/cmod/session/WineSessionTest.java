package com.winlator.cmod.session;

import com.winlator.cmod.core.EnvVars;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class WineSessionTest {
    @Rule public final TemporaryFolder files = new TemporaryFolder();

    @Test public void onlyOneOwnerMaySweepAndAnOldReleaseCannotUnlockANewerSession() throws Exception {
        WineSessionLease first = WineSessionLease.acquire(files.getRoot());
        assertNotNull(first);
        assertNull(WineSessionLease.acquire(files.getRoot()));
        first.close();
        try (WineSessionLease next = WineSessionLease.acquire(files.getRoot())) {
            assertNotNull(next);
            first.close();
            assertNull(WineSessionLease.acquire(files.getRoot()));
        }
    }

    @Test public void recognizesWineButNotHelpersWithSimilarArguments() {
        String root = "/data/user/0/app/files/imagefs";
        assertTrue(WineProcessIdentity.matches(root + "/opt/proton/bin/wineserver", "server", "", root));
        assertTrue(WineProcessIdentity.matches(root + "/usr/bin/box64", "box64", "wine", root));
        assertTrue(WineProcessIdentity.matches("", "C:\\Games\\Long Game.EXE", "", root));
        assertFalse(WineProcessIdentity.matches(root + "/usr/bin/box64", "box64", "other", root));
        assertFalse(WineProcessIdentity.matches("/system/bin/logcat", "logcat", "game.exe", root));
        assertFalse(WineProcessIdentity.matches(root + "-old/bin/wine", "wine", "", root));
        assertFalse(WineProcessIdentity.matches("", "org.example.wine", "wine", root));
    }

    @Test public void recognizesAndroidWinePathsWithoutMatchingOtherUsersOrHelpers() {
        String root = "/data/user/0/app/files/imagefs";
        assertTrue(WineProcessIdentity.matches("/data/data/app/files/imagefs/opt/bin/wineserver", "", "", root));
        assertTrue(WineProcessIdentity.matches("/apex/com.android.runtime/bin/linker64", "services.exe", "", root));
        assertTrue(WineProcessIdentity.matches("/system/bin/linker64", "wineserver", "", root));
        assertFalse(WineProcessIdentity.matches("/system/bin/linker64", "logger", "game.exe", root));
        assertFalse(WineProcessIdentity.matches("/data/user/10/app/files/imagefs/bin/wine", "wine", "", root));
        assertFalse(WineProcessIdentity.matches("/data/data/other/files/imagefs/bin/wine", "wine", "", root));
    }

    @Test public void skipsMatchingOrDisabledWineStamps() {
        assertFalse(WinePrefixUpdate.needed(123, "123\n"));
        assertFalse(WinePrefixUpdate.needed(123, "disable\n"));
        assertTrue(WinePrefixUpdate.needed(123, "122"));
        assertTrue(WinePrefixUpdate.needed(123, null));
        assertTrue(WinePrefixUpdate.needed(123, "invalid"));
    }

    @Test public void preflightDoesNotModifyGameEnvironment() {
        EnvVars game = new EnvVars("DISPLAY=:0 WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/tmp WINEDLLOVERRIDES=mscoree=b");
        EnvVars x11 = WinePrefixUpdate.environment(game, false);
        assertEquals(":0", x11.get("DISPLAY"));
        assertEquals("mscoree=b;mscoree=d", x11.get("WINEDLLOVERRIDES"));
        EnvVars wayland = WinePrefixUpdate.environment(game, true);
        assertFalse(wayland.has("DISPLAY"));
        assertFalse(wayland.has("WAYLAND_DISPLAY"));
        assertFalse(wayland.has("XDG_RUNTIME_DIR"));
        assertEquals("mscoree=b", game.get("WINEDLLOVERRIDES"));
        assertEquals("wayland-0", game.get("WAYLAND_DISPLAY"));
        assertEquals("mscoree=d", WinePrefixUpdate.environment(new EnvVars(), false).get("WINEDLLOVERRIDES"));
    }
}
