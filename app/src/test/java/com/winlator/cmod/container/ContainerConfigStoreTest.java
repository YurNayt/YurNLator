package com.winlator.cmod.container;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class ContainerConfigStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final String CONFIG = "{\"id\":1,\"name\":\"Test\",\"screenSize\":\"1920x1080\",\"wineVersion\":\"Wine\"}";

    @Test public void backupTracksSuccessfulSavesAndRejectsOtherIds() throws Exception {
        File file = folder.newFile(".container");
        assertTrue(ContainerConfigStore.save(file, CONFIG));
        assertNull(ContainerConfigStore.readBackup(file, 2));
        String updated = CONFIG.replace("Test", "Renamed");
        assertTrue(ContainerConfigStore.save(file, updated));
        assertEquals("Renamed", ContainerConfigStore.readBackup(file, 1).getString("name"));
        assertArrayEquals(updated.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
    }

    @Test public void zeroFilledPrimaryIsPreservedBeforeRecovery() throws Exception {
        File file = folder.newFile(".container");
        assertTrue(ContainerConfigStore.save(file, CONFIG));
        byte[] damaged = new byte[4096];
        Files.write(file.toPath(), damaged);
        ContainerConfigStore.preserveDamaged(file);
        assertTrue(ContainerConfigStore.save(file, ContainerConfigStore.readBackup(file, 1).toString()));
        File[] copies = folder.getRoot().listFiles(f -> f.getName().startsWith(".container.damaged-"));
        assertEquals(1, copies.length);
        assertArrayEquals(damaged, Files.readAllBytes(copies[0].toPath()));
    }

    @Test public void rejectsTruncatedIncompleteAndLinkedBackup() throws Exception {
        File file = folder.newFile(".container");
        File backup = ContainerConfigStore.backup(file);
        for (String invalid : new String[]{"", "{", "{\"id\":1}", CONFIG.replace("Wine", "")}) {
            Files.write(backup.toPath(), invalid.getBytes(StandardCharsets.UTF_8));
            assertNull(ContainerConfigStore.readBackup(file, 1));
        }
        Files.delete(backup.toPath());
        Files.write(file.toPath(), CONFIG.getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(backup.toPath(), file.toPath());
        assertNull(ContainerConfigStore.readBackup(file, 1));
    }

    @Test public void failedCommitLeavesBackupAndNoTemporaryFiles() throws Exception {
        File file = folder.newFolder(".container");
        File backup = ContainerConfigStore.backup(file);
        Files.write(backup.toPath(), CONFIG.getBytes(StandardCharsets.UTF_8));
        assertFalse(ContainerConfigStore.save(file, CONFIG.replace("Test", "New")));
        assertEquals("Test", ContainerConfigStore.readBackup(file, 1).getString("name"));
        assertEquals(2, folder.getRoot().list().length);
    }

    @Test public void backupFailureDoesNotRollBackPrimary() throws Exception {
        File file = folder.newFile(".container");
        folder.newFolder(".container.bak");
        assertTrue(ContainerConfigStore.save(file, CONFIG));
        assertArrayEquals(CONFIG.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
    }
}
