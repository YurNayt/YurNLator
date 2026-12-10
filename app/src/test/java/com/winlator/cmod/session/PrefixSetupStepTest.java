package com.winlator.cmod.session;

import org.junit.Test;

import static org.junit.Assert.*;

public class PrefixSetupStepTest {
    @Test public void successfulOperationCommitsMarker() {
        final boolean[] marker = {false};
        assertTrue(PrefixSetupStep.applyIfNeeded(false, () -> true, () -> {
            marker[0] = true;
            return true;
        }));
        assertTrue(marker[0]);
    }

    @Test public void templateExtractionFailureDoesNotCommitImageVersion() {
        final boolean[] marker = {false};
        boolean result = PrefixSetupStep.applyIfNeeded(false,
                () -> false, // Template extraction failed.
                () -> { marker[0] = true; return true; });
        assertFalse(result);
        assertFalse(marker[0]);
    }

    @Test public void dxWrapperFailureDoesNotCommitItsMarker() {
        final boolean[] marker = {false};
        boolean result = PrefixSetupStep.applyIfNeeded(false,
                () -> false, // DXWrapper installer reports failure.
                () -> { marker[0] = true; return true; });
        assertFalse(result);
        assertFalse(marker[0]);
    }

    @Test public void windowsComponentsFailureDoesNotCommitItsMarker() {
        final boolean[] marker = {false};
        boolean result = PrefixSetupStep.applyIfNeeded(false,
                () -> false, // A component extraction or registry edit failed.
                () -> { marker[0] = true; return true; });
        assertFalse(result);
        assertFalse(marker[0]);
    }

    @Test public void failedOperationIsRetriedOnNextRun() {
        final int[] attempts = {0};
        final boolean[] marker = {false};
        assertFalse(PrefixSetupStep.applyIfNeeded(false, () -> {
            attempts[0]++;
            return false;
        }, () -> { marker[0] = true; return true; }));
        assertFalse(marker[0]);

        assertTrue(PrefixSetupStep.applyIfNeeded(marker[0], () -> {
            attempts[0]++;
            return true;
        }, () -> { marker[0] = true; return true; }));
        assertEquals(2, attempts[0]);
        assertTrue(marker[0]);
    }

    @Test public void markerCommitFailureReportsFailure() {
        assertFalse(PrefixSetupStep.applyIfNeeded(false, () -> true, () -> false));
    }

    @Test public void appliedStepSkipsReinstallationAndKeepsMarker() {
        final int[] attempts = {0};
        assertTrue(PrefixSetupStep.applyIfNeeded(true, () -> {
            attempts[0]++;
            return false;
        }, () -> {
            attempts[0]++;
            return false;
        }));
        assertEquals(0, attempts[0]);
    }
}
