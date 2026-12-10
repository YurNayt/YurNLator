package com.winlator.cmod.container;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

public class ContainerFileOpsTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void copyNameIsUniqueAgainstCaseInsensitiveExistingNames() {
        assertEquals("Game (copy) 3", ContainerFileOps.uniqueCopyName(
                "Game", "copy", Arrays.asList("Game (copy)", "game (COPY) 2")));
    }

    @Test public void recoveryDeletesOnlyAValidUnownedIncompleteCopy() throws Exception {
        File home = temporaryFolder.newFolder("recovery-home");
        int id = 12;
        String operationId = java.util.UUID.randomUUID().toString();
        File temporary = new File(home, ".container-copy-" + id + "-" + operationId);
        assertTrue(temporary.mkdirs());
        Files.writeString(new File(temporary, "partial-file").toPath(), "partial");
        File state = ContainerFileOps.createCopyOperationState(home, id, "Container copy", operationId);
        assertNotNull(state);

        int recovered = ContainerFileOps.recoverIncompleteCopies(home, "xuser",
                java.util.Collections.emptySet(), com.winlator.cmod.core.FileUtils::delete, null);

        assertEquals(1, recovered);
        assertFalse(temporary.exists());
        assertFalse(state.exists());
    }

    @Test public void recoveryLeavesAnActiveCopyUntouched() throws Exception {
        File home = temporaryFolder.newFolder("active-recovery-home");
        int id = 13;
        String operationId = java.util.UUID.randomUUID().toString();
        File temporary = new File(home, ".container-copy-" + id + "-" + operationId);
        assertTrue(temporary.mkdirs());
        File state = ContainerFileOps.createCopyOperationState(home, id, "Container copy", operationId);
        assertNotNull(state);

        int recovered = ContainerFileOps.recoverIncompleteCopies(home, "xuser",
                java.util.Collections.singleton(operationId), com.winlator.cmod.core.FileUtils::delete, null);

        assertEquals(0, recovered);
        assertTrue(temporary.isDirectory());
        assertTrue(state.isFile());
    }

    @Test public void recoveryLeavesUnmarkedLegacyStagingDirectoryUntouched() throws Exception {
        File home = temporaryFolder.newFolder("legacy-recovery-home");
        File legacy = new File(home, ".container-copy-14-legacy");
        assertTrue(legacy.mkdirs());
        Files.writeString(new File(legacy, ".container").toPath(), "legacy data");

        assertEquals(0, ContainerFileOps.recoverIncompleteCopies(home, "xuser",
                java.util.Collections.emptySet(), com.winlator.cmod.core.FileUtils::delete, null));

        assertTrue(legacy.isDirectory());
        assertTrue(new File(legacy, ".container").isFile());
    }

    @Test public void recoveryNeverDeletesAConflictingPublishedContainer() throws Exception {
        File home = temporaryFolder.newFolder("published-recovery-home");
        int id = 15;
        String operationId = java.util.UUID.randomUUID().toString();
        File temporary = new File(home, ".container-copy-" + id + "-" + operationId);
        File published = new File(home, "xuser-" + id);
        assertTrue(temporary.mkdirs());
        assertTrue(published.mkdirs());
        File state = ContainerFileOps.createCopyOperationState(home, id, "Container copy", operationId);
        assertNotNull(state);

        assertEquals(0, ContainerFileOps.recoverIncompleteCopies(home, "xuser",
                java.util.Collections.emptySet(), com.winlator.cmod.core.FileUtils::delete, null));

        assertTrue(temporary.isDirectory());
        assertTrue(published.isDirectory());
        assertTrue(state.isFile());
    }

    @Test public void creationRecoveryDeletesOnlyStrictInactiveStagingDirectories() throws Exception {
        File home = temporaryFolder.newFolder("settings-create-recovery-home");
        String uuid = java.util.UUID.randomUUID().toString();
        File orphan = new File(home, ".container-create-21-" + uuid);
        assertTrue(orphan.mkdirs());
        Files.writeString(new File(orphan, "partial").toPath(), "partial");
        File malformed = new File(home, ".container-create-legacy");
        assertTrue(malformed.mkdirs());

        int recovered = ContainerFileOps.recoverIncompleteContainerCreations(home,
                java.util.Collections.emptySet(), com.winlator.cmod.core.FileUtils::delete, null);

        assertEquals(1, recovered);
        assertFalse(orphan.exists());
        assertTrue(malformed.isDirectory());
    }

    @Test public void creationRecoveryLeavesAnActiveStagingDirectoryUntouched() throws Exception {
        File home = temporaryFolder.newFolder("active-settings-create-home");
        String name = ".container-create-22-" + java.util.UUID.randomUUID();
        File active = new File(home, name);
        assertTrue(active.mkdirs());
        Files.writeString(new File(active, "partial").toPath(), "partial");

        int recovered = ContainerFileOps.recoverIncompleteContainerCreations(home,
                java.util.Collections.singleton(name), com.winlator.cmod.core.FileUtils::delete, null);

        assertEquals(0, recovered);
        assertTrue(active.isDirectory());
        assertTrue(new File(active, "partial").isFile());
    }

    @Test public void creationRecoveryLeavesStagingWhenDeletionFails() throws Exception {
        File home = temporaryFolder.newFolder("failed-settings-create-home");
        File staging = new File(home, ".container-create-23-" + java.util.UUID.randomUUID());
        assertTrue(staging.mkdirs());

        int recovered = ContainerFileOps.recoverIncompleteContainerCreations(home,
                java.util.Collections.emptySet(), ignored -> false, null);

        assertEquals(0, recovered);
        assertTrue(staging.isDirectory());
    }

    @Test public void deleteSuccessVerifiesDirectoryIsGone() throws Exception {
        File target = temporaryFolder.newFolder("to-delete");
        Files.writeString(new File(target, "file").toPath(), "data");
        assertTrue(ContainerFileOps.deleteAndVerify(target, com.winlator.cmod.core.FileUtils::delete));
        assertFalse(target.exists());
    }

    @Test public void deleteAndVerifyReportsSeparateDeleteAndVerificationTimings() throws Exception {
        File target = temporaryFolder.newFolder("timed-delete");
        Files.writeString(new File(target, "file").toPath(), "data");
        java.util.List<String> stages = new java.util.ArrayList<>();

        assertTrue(ContainerFileOps.deleteAndVerify(27, target, com.winlator.cmod.core.FileUtils::delete,
                (id, stage, durationMs, success, error) -> {
                    assertEquals(27, id);
                    assertTrue(durationMs >= 0);
                    assertTrue(success);
                    assertNull(error);
                    stages.add(stage);
                }));

        assertEquals(java.util.Arrays.asList("recursive_delete", "verify_absent"), stages);
    }

    @Test public void deleteAndVerifyReportsVerificationFailureSeparately() throws Exception {
        File target = temporaryFolder.newFolder("timed-delete-failure");
        java.util.List<String> stages = new java.util.ArrayList<>();

        assertFalse(ContainerFileOps.deleteAndVerify(28, target, ignored -> false,
                (id, stage, durationMs, success, error) -> stages.add(stage + ":" + success)));

        assertEquals(java.util.Arrays.asList("recursive_delete:false", "verify_absent:false"), stages);
        assertTrue(target.isDirectory());
    }
}
