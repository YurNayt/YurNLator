package com.winlator.cmod.container;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

public class ContainerFileOpsTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void copiedConfigPreservesSettingsAndGetsNewIdentity() throws Exception {
        JSONObject source = new JSONObject()
                .put("id", 7)
                .put("name", "Original")
                .put("emulator", "Box64")
                .put("graphicsDriverConfig", "version=custom;gpuName=Device")
                .put("rendererNative", true)
                .put("futureSetting", new JSONObject().put("mode", "kept"));

        JSONObject copied = ContainerFileOps.prepareCopyConfig(source, 19, "Original (copy)");

        assertEquals(7, source.getInt("id"));
        assertEquals("Original", source.getString("name"));
        assertEquals(19, copied.getInt("id"));
        assertEquals("Original (copy)", copied.getString("name"));
        assertEquals("Box64", copied.getString("emulator"));
        assertTrue(ContainerFileOps.preservesSettings(source, copied));
    }

    @Test public void legacyConfigUsesEstablishedEmulatorDefault() throws Exception {
        JSONObject source = new JSONObject().put("id", 3).put("name", "Legacy");
        JSONObject copied = ContainerFileOps.prepareCopyConfig(source, 4, "Legacy (copy)");
        assertEquals(Container.DEFAULT_EMULATOR, copied.getString("emulator"));
        assertTrue(ContainerFileOps.preservesSettings(source, copied));
    }

    @Test public void malformedExistingEmulatorIsRejectedInsteadOfMasked() throws Exception {
        JSONObject source = new JSONObject().put("id", 2).put("name", "Bad").put("emulator", JSONObject.NULL);
        try {
            ContainerFileOps.prepareCopyConfig(source, 3, "Bad (copy)");
            fail("Expected malformed runtime setting to be rejected");
        } catch (org.json.JSONException expected) {
            assertEquals(2, source.getInt("id"));
            assertEquals(JSONObject.NULL, source.opt("emulator"));
        }
    }

    @Test public void copyNameIsUniqueAgainstCaseInsensitiveExistingNames() {
        assertEquals("Game (copy) 3", ContainerFileOps.uniqueCopyName(
                "Game", "copy", Arrays.asList("Game (copy)", "game (COPY) 2")));
    }

    @Test public void atomicConfigWriteCanBeReadBackAndVerified() throws Exception {
        File dir = temporaryFolder.newFolder("config");
        File config = new File(dir, ".container");
        JSONObject source = new JSONObject().put("id", 1).put("name", "A").put("emulator", "FEXCore");
        JSONObject copy = ContainerFileOps.prepareCopyConfig(source, 2, "A (copy)");

        assertTrue(ContainerFileOps.writeJsonAtomically(config, copy.toString()));
        JSONObject readBack = new JSONObject(Files.readString(config.toPath()));
        assertTrue(ContainerFileOps.hasIdentity(config, 2, "A (copy)", true));
        assertTrue(ContainerFileOps.preservesSettings(source, readBack));
    }

    @Test public void copiedContainerIsPublishedOnlyAfterFullTreeAndConfigAreReady() throws Exception {
        File source = temporaryFolder.newFolder("source-prefix");
        JSONObject sourceConfig = new JSONObject()
                .put("id", 5)
                .put("name", "Source")
                .put("emulator", "FEXCore")
                .put("rendererNative", true)
                .put("graphicsDriverConfig", "version=driver")
                .put("extraData", new JSONObject().put("setting", "kept"));
        Files.writeString(new File(source, ".container").toPath(), sourceConfig.toString());
        Files.writeString(new File(source, "prefix-data").toPath(), "complete");

        File temporary = new File(temporaryFolder.getRoot(), ".copying-6");
        File published = new File(temporaryFolder.getRoot(), "user-6");
        assertTrue(com.winlator.cmod.core.FileUtils.copy(source, temporary));
        assertFalse(published.exists());
        JSONObject copyConfig = ContainerFileOps.prepareCopyConfig(sourceConfig, 6, "Source (copy)");
        assertTrue(ContainerFileOps.writeJsonAtomically(new File(temporary, ".container"), copyConfig.toString()));
        assertTrue(ContainerFileOps.hasIdentity(new File(temporary, ".container"), 6, "Source (copy)", true));
        assertTrue(ContainerFileOps.preservesSettings(sourceConfig, new JSONObject(Files.readString(new File(temporary, ".container").toPath()))));

        assertTrue(ContainerFileOps.publishCopiedDirectory(temporary, published));
        assertTrue(published.isDirectory());
        assertEquals("complete", Files.readString(new File(published, "prefix-data").toPath()));
        assertEquals("Source", new JSONObject(Files.readString(new File(source, ".container").toPath())).getString("name"));
        assertEquals("complete", Files.readString(new File(source, "prefix-data").toPath()));
    }

    @Test public void failedDirectoryPublishLeavesFinalPathAbsent() throws Exception {
        File temporary = temporaryFolder.newFolder("partial-copy");
        File finalDirectory = new File(temporaryFolder.getRoot(), "user-20");
        assertFalse(ContainerFileOps.publishCopiedDirectory(temporary, finalDirectory));
        assertFalse(finalDirectory.exists());
        assertTrue(temporary.exists());
    }

    @Test public void failedConfigWriteIsReported() throws Exception {
        File parentIsFile = temporaryFolder.newFile("not-a-directory");
        File config = new File(parentIsFile, ".container");
        assertFalse(ContainerFileOps.writeJsonAtomically(config, "{}"));
    }

    @Test public void recursiveCopyFailsWhenAChildFileCannotBeWritten() throws Exception {
        File source = temporaryFolder.newFolder("source");
        Files.writeString(new File(source, "blocked").toPath(), "data");
        File destination = temporaryFolder.newFolder("destination");
        new File(destination, "blocked").mkdir();

        assertFalse(com.winlator.cmod.core.FileUtils.copy(source, destination));
        assertTrue(new File(destination, "blocked").isDirectory());
    }

    @Test public void recursiveCopyPreservesRelativeSymlinks() throws Exception {
        File source = temporaryFolder.newFolder("links");
        Files.writeString(new File(source, "target").toPath(), "ok");
        Files.createSymbolicLink(new File(source, "alias").toPath(), java.nio.file.Paths.get("target"));
        File destination = new File(temporaryFolder.getRoot(), "links-copy");

        assertTrue(com.winlator.cmod.core.FileUtils.copy(source, destination));
        assertTrue(Files.isSymbolicLink(new File(destination, "alias").toPath()));
        assertEquals("target", Files.readSymbolicLink(new File(destination, "alias").toPath()).toString());
    }

    @Test public void deleteSuccessVerifiesDirectoryIsGone() throws Exception {
        File target = temporaryFolder.newFolder("to-delete");
        Files.writeString(new File(target, "file").toPath(), "data");
        assertTrue(ContainerFileOps.deleteAndVerify(target, com.winlator.cmod.core.FileUtils::delete));
        assertFalse(target.exists());
    }

    @Test public void failedDeleteDoesNotClaimSuccessOrRemoveRecord() throws Exception {
        File target = temporaryFolder.newFolder("retained");
        assertFalse(ContainerFileOps.deleteAndVerify(target, ignored -> false));
        assertTrue(target.exists());
    }
}
