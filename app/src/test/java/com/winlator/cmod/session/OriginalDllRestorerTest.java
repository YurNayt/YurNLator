package com.winlator.cmod.session;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class OriginalDllRestorerTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void restoresAndVerifiesOriginalDll() throws Exception {
        File source = temporaryFolder.newFile("wine-d3d11.dll");
        File destination = new File(temporaryFolder.getRoot(), "prefix-d3d11.dll");
        byte[] content = new byte[]{1, 2, 3, 4};
        Files.write(source.toPath(), content);

        assertTrue(OriginalDllRestorer.restore(source, destination, (from, to) -> {
            try {
                Files.copy(from.toPath(), to.toPath());
                return true;
            } catch (Exception e) {
                return false;
            }
        }));
        assertArrayEquals(content, Files.readAllBytes(destination.toPath()));
    }

    @Test public void reportsFailedDllCopy() throws Exception {
        File source = temporaryFolder.newFile("wine-d3d11-fail.dll");
        Files.write(source.toPath(), new byte[]{1});
        File destination = new File(temporaryFolder.getRoot(), "prefix-d3d11-fail.dll");

        assertFalse(OriginalDllRestorer.restore(source, destination, (from, to) -> false));
        assertFalse(destination.exists());
    }
}
