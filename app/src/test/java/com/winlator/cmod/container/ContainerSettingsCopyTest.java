package com.winlator.cmod.container;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;

import static org.junit.Assert.*;

public class ContainerSettingsCopyTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void preparesFreshIdentityAndPreservesSettingsAndUnknownExtras() throws Exception {
        JSONObject extras = new JSONObject()
                .put("imgVersion", "old-prefix")
                .put("installedOpenGLDriver", "old-prefix")
                .put("prefixWineVersion", "old-prefix")
                .put("graphicsDriver", "applied")
                .put("dxwrapper", "applied")
                .put("wincomponents", "applied")
                .put("desktopTheme", "applied")
                .put("startupSelection", "applied")
                .put("box64Version", "applied")
                .put("fexcoreVersion", "applied")
                .put("fexcoreBundledRevision", "applied")
                .put("userLaunchOption", "-custom")
                .put("futurePreference", new JSONObject().put("value", 42));
        JSONObject source = new JSONObject()
                .put("id", 5).put("name", "Source").put("wineVersion", "Proton-test")
                .put("emulator", "FEXCore").put("graphicsDriver", "freedreno")
                .put("dxwrapper", "dxvk").put("wincomponents", "vcrun2019")
                .put("startupSelection", 2).put("desktopTheme", "DARK,COLOR,#000000")
                .put("extraData", extras);

        JSONObject copy = ContainerSettingsCopy.prepare(source, "Fresh copy");

        assertFalse(copy.has("id"));
        assertEquals("Fresh copy", copy.getString("name"));
        assertEquals("Proton-test", copy.getString("wineVersion"));
        assertEquals("FEXCore", copy.getString("emulator"));
        assertEquals("freedreno", copy.getString("graphicsDriver"));
        assertEquals("dxvk", copy.getString("dxwrapper"));
        assertEquals("vcrun2019", copy.getString("wincomponents"));
        assertEquals(2, copy.getInt("startupSelection"));
        assertEquals("DARK,COLOR,#000000", copy.getString("desktopTheme"));
        JSONObject copiedExtras = copy.getJSONObject("extraData");
        for (String marker : Arrays.asList("imgVersion", "installedOpenGLDriver", "prefixWineVersion",
                "graphicsDriver", "dxwrapper", "wincomponents", "desktopTheme", "startupSelection",
                "box64Version", "fexcoreVersion", "fexcoreBundledRevision")) {
            assertFalse("marker should be reset: " + marker, copiedExtras.has(marker));
        }
        assertEquals("-custom", copiedExtras.getString("userLaunchOption"));
        assertEquals(42, copiedExtras.getJSONObject("futurePreference").getInt("value"));
        assertEquals(5, source.getInt("id"));
        assertEquals("Source", source.getString("name"));
        assertTrue(source.getJSONObject("extraData").has("imgVersion"));
    }

    @Test public void mergeEditedOverlaysEditorValuesButRetainsUnknownSourcePreferences() throws Exception {
        JSONObject source = new JSONObject()
                .put("id", 9).put("name", "Source").put("wineVersion", "wine-9")
                .put("graphicsDriverConfig", "old-config")
                .put("extraData", new JSONObject().put("futurePreference", "kept")
                        .put("userLaunchOption", "source").put("imgVersion", "old"));
        JSONObject edited = new JSONObject()
                .put("id", 99).put("name", "editor supplied")
                .put("wineVersion", "wine-10").put("graphicsDriverConfig", "new-config")
                .put("extraData", new JSONObject().put("userLaunchOption", "edited")
                        .put("openGlDefaultInitialized", "1").put("prefixWineVersion", "must-not-return"));

        JSONObject result = ContainerSettingsCopy.mergeEdited(source, edited, "Chosen name");

        assertFalse(result.has("id"));
        assertEquals("Chosen name", result.getString("name"));
        assertEquals("wine-10", result.getString("wineVersion"));
        assertEquals("new-config", result.getString("graphicsDriverConfig"));
        assertEquals("kept", result.getJSONObject("extraData").getString("futurePreference"));
        assertEquals("edited", result.getJSONObject("extraData").getString("userLaunchOption"));
        assertEquals("1", result.getJSONObject("extraData").getString("openGlDefaultInitialized"));
        assertFalse(result.getJSONObject("extraData").has("imgVersion"));
        assertFalse(result.getJSONObject("extraData").has("prefixWineVersion"));
        assertEquals("Source", source.getString("name"));
        assertEquals("wine-9", source.getString("wineVersion"));
    }

    @Test public void onlyAvailableReadableDrivePathsAreRetained() throws Exception {
        File available = temporaryFolder.newFolder("drive");
        String encoded = "E:" + available.getAbsolutePath() + "F:/path/that/does/not/exist";

        assertEquals("E:" + available.getAbsolutePath(), ContainerSettingsCopy.availableDrives(encoded));
        assertEquals("", ContainerSettingsCopy.availableDrives(""));
    }

    @Test public void componentChoiceUsesEditedSelectionOrCleanPrefixDefaults() throws Exception {
        JSONObject source = new JSONObject().put("dxcomponents", "directsound=1")
                .put("extraData", new JSONObject().put("wincomponents", "already installed"));
        JSONObject edited = new JSONObject().put("wincomponents", "vcrun2010=0");

        JSONObject legacy = ContainerSettingsCopy.prepareForCopy(source, null, "Copy", true);
        assertEquals("directsound=1", legacy.getString("wincomponents"));
        JSONObject selected = ContainerSettingsCopy.prepareForCopy(source, edited, "Copy", true);
        assertEquals("vcrun2010=0", selected.getString("wincomponents"));
        assertFalse(selected.has("dxcomponents"));
        assertFalse(selected.getJSONObject("extraData").has("wincomponents"));
        assertEquals(Container.DEFAULT_WINCOMPONENTS,
                ContainerSettingsCopy.prepareForCopy(source, edited, "Copy", false).getString("wincomponents"));
        assertEquals("directsound=1", source.getString("dxcomponents"));
        assertEquals("already installed", source.getJSONObject("extraData").getString("wincomponents"));
    }
}
