package com.winlator.cmod.session;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class WinComponentsProgressTest {
    private static WinComponentsProgress.ProgressWriter writer() {
        return (installed, active) -> true;
    }

    @Test public void oldAggregateMarkerIsNotUsedAsInstallationProof() {
        // Legacy marker is deliberately not an input to the progress model: with no v2 file,
        // every selected item must be applied regardless of the old aggregate string.
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        List<String> attempted = new ArrayList<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> { attempted.add(id); return true; }, writer()));
        assertEquals(Arrays.asList("a", "b"), attempted);
    }

    @Test public void partialLegacyMigrationCanRetryAndThenRunsOnlyOnce() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        List<String> first = new ArrayList<>();
        assertFalse(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> { first.add(id); return !id.equals("b"); }, writer()));
        assertEquals("1", installed.get("a"));
        assertEquals("pending:1", installed.get("b"));

        List<String> retry = new ArrayList<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> { retry.add(id); return true; }, writer()));
        assertEquals(Arrays.asList("b"), retry);
        assertTrue(WinComponentsProgress.allApplied("a=1,b=1", installed, active));
        retry.clear();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> { retry.add(id); return true; }, writer()));
        assertTrue(retry.isEmpty());
    }

    @Test public void legacyFlatProgressGetsOneTimeActiveSetMigration() {
        HashMap<String, String> legacyV1 = new HashMap<>();
        legacyV1.put("a", "1");
        Set<String> migratedActive = WinComponentsProgress.activeFromLegacyProgress(legacyV1);
        assertTrue(WinComponentsProgress.allApplied("a=1", legacyV1, migratedActive));
        final int[] writes = {0};
        assertTrue(WinComponentsProgress.applyPending("a=1", legacyV1, migratedActive, true,
                (id, value) -> { throw new AssertionError("A successful individual state must not be reinstalled during format migration"); },
                (saved, active) -> { writes[0]++; return true; }));
        assertEquals(1, writes[0]);
    }

    @Test public void excludedComponentIsInactiveAndMustBeReappliedWhenAddedBack() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> true, writer()));
        assertFalse(WinComponentsProgress.allApplied("a=1", installed, active));
        assertTrue(WinComponentsProgress.applyPending("a=1", installed, active, false,
                (id, value) -> { throw new AssertionError("Excluding a component must not reinstall remaining entries"); }, writer()));
        assertEquals("1", installed.get("b")); // retained installation history; no rollback
        assertFalse(active.contains("b"));

        List<String> readded = new ArrayList<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=1", installed, active, false,
                (id, value) -> { readded.add(id); return true; }, writer()));
        assertEquals(Arrays.asList("b"), readded);
    }

    @Test public void excludingOneComponentPreservesOtherComponentsProgress() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=0,c=1", installed, active, false,
                (id, value) -> true, writer()));
        assertTrue(WinComponentsProgress.applyPending("a=1,c=1", installed, active, false,
                (id, value) -> { throw new AssertionError("Unchanged selected components must not reinstall"); }, writer()));
        assertTrue(active.containsAll(Arrays.asList("a", "c")));
        assertFalse(active.contains("b"));
    }

    @Test public void orderChangeDoesNotResetProgress() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        assertTrue(WinComponentsProgress.applyPending("a=1,b=0,c=1", installed, active, false,
                (id, value) -> true, writer()));
        List<String> attempted = new ArrayList<>();
        assertTrue(WinComponentsProgress.applyPending("c=1,a=1,b=0", installed, active, false,
                (id, value) -> { attempted.add(id); return true; }, writer()));
        assertTrue(attempted.isEmpty());
    }

    @Test public void emptySelectionDeactivatesAllWithoutDeletingInstalledFilesOrHistory() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        assertTrue(WinComponentsProgress.applyPending("a=1", installed, active, false,
                (id, value) -> true, writer()));
        assertFalse(WinComponentsProgress.allApplied("", installed, active));
        assertTrue(WinComponentsProgress.applyPending("", installed, active, false,
                (id, value) -> { throw new AssertionError("Empty selection must not install or rollback components"); }, writer()));
        assertEquals("1", installed.get("a"));
        assertTrue(active.isEmpty());
    }

    @Test public void failedPersistencePreventsInstallationAndKeepsPriorActiveStatus() {
        HashMap<String, String> installed = new HashMap<>();
        HashSet<String> active = new HashSet<>();
        installed.put("a", "0");
        active.add("a");
        assertFalse(WinComponentsProgress.applyPending("a=1", installed, active, false,
                (id, value) -> { throw new AssertionError("No install before pending status is persisted"); },
                (saved, selected) -> false));
        assertEquals("0", installed.get("a"));
        assertTrue(active.contains("a"));
    }
}
