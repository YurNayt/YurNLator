package com.winlator.cmod.session;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public class PanvkLogTailTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void recoversMissingFatalOnceAcrossPartialLine() throws Exception {
        File file = temp.newFile("launcher.panvk-system.log");
        String prefix = "12-22 13:34:49.027 28993 29458 E MESA    : kbase: ";
        String first = prefix + "CSF group 0 fatal error\n";
        String last = prefix + "CSF group 1 fatal error\n";
        Files.write(file.toPath(), (first + "partial").getBytes(StandardCharsets.UTF_8));
        for (int pass = 0; pass < 2; pass++) {
            PanvkLogTail.recover(file, new BufferedReader(new StringReader(first + "ignored\n" + last)));
        }
        assertEquals(first + "partial\n" + last, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }
}
