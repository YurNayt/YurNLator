package com.winlator.cmod.session;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;

public class WinComponentFilesPathTest {
    @Test public void progressFileLivesInTheSelectedContainersWinePrefix() {
        File containerRoot = new File("/imagefs/home/xuser-42");

        assertEquals(new File(containerRoot, ".wine/.wincomponents-progress.json"),
                WinComponentFiles.progressFile(containerRoot));
    }
}
