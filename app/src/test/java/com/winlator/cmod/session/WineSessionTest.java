package com.winlator.cmod.session;

import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.EnvironmentManager;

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

    @Test public void closingLeaseIsDistinctFromAnActiveGuest() throws Exception {
        try (WineSessionLease lease = WineSessionLease.acquire(files.getRoot())) {
            assertFalse(WineSessionLease.isClosing());
            lease.markClosing();
            assertTrue(WineSessionLease.isClosing());
            assertNull(WineSessionLease.acquire(files.getRoot()));
        }
        assertFalse(WineSessionLease.isClosing());
        try (WineSessionLease next = WineSessionLease.acquire(files.getRoot())) {
            assertNotNull(next);
            assertFalse(WineSessionLease.isClosing());
        }
    }

    private static final String DESKTOP = "wine explorer /desktop=shell,1280x720 winhandler.exe \"wfm.exe\"";

    @Test public void desktopCanRecoverOnceBeforeItsFirstFrame() {
        DesktopStartup startup = new DesktopStartup();
        assertTrue(startup.claimRetry(DESKTOP, false, 300));
        assertFalse(startup.claimRetry(DESKTOP, false, 150));
        assertTrue(startup.failedBeforeDisplay());
        startup.displayed();
        assertFalse(startup.failedBeforeDisplay());
        assertFalse(startup.pending());
    }

    @Test public void noRecoveryForVisibleDesktopLateExitOrOtherCommands() {
        DesktopStartup startup = new DesktopStartup();
        assertFalse(startup.claimRetry(DESKTOP, true, 500));
        assertFalse(startup.claimRetry(DESKTOP.replace("wfm.exe", "game.exe"), false, 500));
        assertFalse(startup.claimRetry(DESKTOP, false, 8000));
        startup.displayed();
        assertFalse(startup.claimRetry(DESKTOP, false, 500));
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

    @Test public void recognizesOnlyInstalledWineBinariesOfThisPackageAndUser() {
        String root = "/data/user/0/app/files/imagefs";
        String contents = "/data/data/app/files/contents/";
        String proton = contents + "Proton/Proton-11.0-3-arm64ec-v21-21/bin/";
        assertTrue(WineProcessIdentity.matches(proton + "wineserver", "", "", root));
        assertTrue(WineProcessIdentity.matches(proton + "wine-preloader", "game.exe", "", root));
        assertTrue(WineProcessIdentity.matches(contents + "Wine/runtime/bin/wine64", "", "", root));
        assertFalse(WineProcessIdentity.matches(proton + "helper", "game.exe", "", root));
        assertFalse(WineProcessIdentity.matches(proton + "wine", "wine", "", root.replace("/0/", "/10/")));
        assertFalse(WineProcessIdentity.matches(proton + "wine", "wine", "", root.replace("/app/", "/other/")));
        for (String path : new String[]{"DXVK/v/bin/", "Proton/../bin/", "Wine/a/b/bin/", "Wine/a/lib/"})
            assertFalse(WineProcessIdentity.matches(contents + path + "wine", "wine", "", root));
    }

    @Test public void incompleteProcessListsCannotConfirmShutdown() {
        assertFalse(WineProcessIdentity.hasProcessList(null, 42));
        assertFalse(WineProcessIdentity.hasProcessList(new String[0], 42));
        assertFalse(WineProcessIdentity.hasProcessList(new String[]{"self", "142"}, 42));
        assertTrue(WineProcessIdentity.hasProcessList(new String[]{"self", "42"}, 42));
    }

    @Test public void readsProcessStartTicksAfterNamesWithParentheses() {
        assertEquals("12345", WineProcessIdentity.startTicks(
                "42 (game (test)) S 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 12345 23"));
        assertEquals("?", WineProcessIdentity.startTicks("42 (wine) S"));
    }

    @Test public void completedGuestsCannotBlockTheNextLaunch() {
        assertEquals("", WineProcessIdentity.liveName("123 (wineserver) Z 1 0"));
        assertEquals("", WineProcessIdentity.liveName("123 (explorer.exe) X 1 0"));
        assertEquals("", WineProcessIdentity.liveName("123 (wine)"));
        assertEquals("wine", WineProcessIdentity.liveName("123 (wine) S 1 0"));
        assertEquals("game (1).exe", WineProcessIdentity.liveName("123 (game (1).exe) T 1 0"));
    }

    @Test public void skipsMatchingOrDisabledWineStamps() {
        assertFalse(WinePrefixUpdate.needed(123, "123\n"));
        assertFalse(WinePrefixUpdate.needed(123, "disable\n"));
        assertTrue(WinePrefixUpdate.needed(123, "122"));
        assertTrue(WinePrefixUpdate.needed(123, null));
        assertTrue(WinePrefixUpdate.needed(123, "invalid"));
    }

    @Test public void launchOverridesAreLocalAndPreserveEmbeddedEquals() {
        java.util.Map<String, String> wine = new java.util.HashMap<>();
        java.util.Map<String, String> audio = new java.util.HashMap<>();
        EnvironmentManager.applyTo(wine, new String[]{"WINEDLLOVERRIDES=dxgi=n,b", "DISPLAY=:0"});
        EnvironmentManager.applyTo(audio, new String[]{"DISPLAY=:1"});
        assertEquals("dxgi=n,b", wine.get("WINEDLLOVERRIDES"));
        assertEquals(":0", wine.get("DISPLAY"));
        assertFalse(audio.containsKey("WINEDLLOVERRIDES"));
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
