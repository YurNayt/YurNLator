package com.winlator.cmod.container;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class RegistryRecoveryTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final byte[] GOOD = "WINE REGISTRY Version 2\n\n#arch=win64\n\n[Software]\n".getBytes(StandardCharsets.UTF_8);

    private File fixture() throws IOException {
        File dir = tmp.newFolder("registry");
        Files.write(new File(dir, "system.reg").toPath(), new byte[1024]);
        Files.write(new File(dir, "userdef.reg").toPath(), GOOD);
        return dir;
    }

    private File replacements() throws IOException {
        File stage = tmp.newFolder("stage");
        for (String name : Arrays.asList("system.reg", "user.reg")) Files.write(new File(stage, name).toPath(), GOOD);
        return stage;
    }

    @Test public void replacesOnlyDamagedFilesAndKeepsOriginals() throws Exception {
        File dir = fixture();
        List<String> damaged = RegistryRecovery.damaged(dir);
        assertEquals(Arrays.asList("system.reg", "user.reg"), damaged);
        RegistryRecovery.restore(dir, replacements(), damaged, () -> true);
        assertTrue(RegistryRecovery.damaged(dir).isEmpty());
        File[] backups = dir.listFiles(f -> f.getName().startsWith(".registry-backup-"));
        assertEquals(1, backups.length);
        assertArrayEquals(new byte[1024], Files.readAllBytes(new File(backups[0], "system.reg").toPath()));
        assertFalse(new File(backups[0], "userdef.reg").exists());
    }

    @Test public void refusesStaleConfirmation() throws Exception {
        File dir = fixture();
        List<String> damaged = RegistryRecovery.damaged(dir);
        Files.write(new File(dir, "system.reg").toPath(), GOOD);
        assertThrows(IOException.class, () -> RegistryRecovery.restore(dir, replacements(), damaged, () -> true));
        assertFalse(new File(dir, "user.reg").exists());
    }

    @Test public void rejectsWrongArchitectureBeforeWriting() throws Exception {
        File dir = fixture(), stage = replacements();
        Files.write(new File(stage, "user.reg").toPath(),
                "WINE REGISTRY Version 2\n#arch=win32\n[Test]\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> RegistryRecovery.restore(dir, stage, RegistryRecovery.damaged(dir), () -> true));
        assertArrayEquals(new byte[1024], Files.readAllBytes(new File(dir, "system.reg").toPath()));
    }

    @Test public void rollsBackWhenSecondFileCannotBeStaged() throws Exception {
        File dir = fixture(), stage = replacements();
        Files.createDirectory(new File(stage, "user.reg.ready").toPath());
        assertThrows(IOException.class, () -> RegistryRecovery.restore(dir, stage, RegistryRecovery.damaged(dir), () -> true));
        assertArrayEquals(new byte[1024], Files.readAllBytes(new File(dir, "system.reg").toPath()));
    }

    @Test public void rollsBackRegistryAndMarkersOnSaveFailure() throws Exception {
        File dir = fixture();
        File marker = new File(dir, ".update-timestamp");
        Files.write(marker.toPath(), new byte[]{1});
        assertThrows(IOException.class, () -> RegistryRecovery.restore(dir, replacements(), RegistryRecovery.damaged(dir), () -> false));
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(marker.toPath()));
        assertFalse(new File(dir, "user.reg").exists());
        assertArrayEquals(new byte[1024], Files.readAllBytes(new File(dir, "system.reg").toPath()));
    }

    @Test public void refusesLinkedRegistry() throws Exception {
        File dir = fixture();
        Files.createSymbolicLink(new File(dir, "user.reg").toPath(), new File(dir, "system.reg").toPath());
        assertThrows(IOException.class, () -> RegistryRecovery.damaged(dir));
    }
}
