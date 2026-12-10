package com.winlator.cmod.container;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ShortcutAssetsTest {
    @Test public void artworkUsesRecordAndContainerInsteadOfDesktopName() {
        File first = new File("/prefix-1");
        File second = new File("/prefix-2");
        String id = "e2082ea7-a14a-4da3-9967-f0535e7d588f";
        String cloneId = "5819b6bd-20ef-4199-89f2-4c15542b174e";
        for (String kind : new String[]{ShortcutAssets.COVER, ShortcutAssets.USER_ICON, ShortcutAssets.AUTO_ICON}) {
            assertNotEquals(ShortcutAssets.file(first, id, kind), ShortcutAssets.file(second, cloneId, kind));
            assertNotEquals(ShortcutAssets.file(first, id, kind), ShortcutAssets.file(first, cloneId, kind));
            assertEquals(new File(first, "app_data/shortcut-artwork/" + id + "/" + kind),
                    ShortcutAssets.file(first, id, kind));
        }
    }
}
