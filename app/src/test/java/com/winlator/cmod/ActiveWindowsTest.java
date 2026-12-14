package com.winlator.cmod;

import com.winlator.cmod.ui.quickmenu.QmWindow;
import com.winlator.cmod.winhandler.ProcessInfo;
import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class ActiveWindowsTest {
    @Test public void readsUnicodeAndKeepsSeparateHandlesForOneProcess() {
        String title = "Окно игры";
        ByteBuffer b = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        for (int id : new int[]{-1, 2}) {
            b.putInt(id).putInt(55).putInt(title.length()).put(title.getBytes(StandardCharsets.UTF_16LE));
        }
        b.putInt(0);
        for (int len = 0; len < b.position(); len++)
            assertNull(ActiveWindows.decode(Arrays.copyOf(b.array(), len), Collections.emptyList()));
        List<QmWindow> rows = ActiveWindows.decode(b.array(),
                Collections.singletonList(new ProcessInfo(55, "game.exe", 0, 0, false)));
        assertEquals(2, rows.size());
        assertEquals(title, rows.get(0).getTitle());
        assertEquals("game.exe", rows.get(1).getProcess());
        assertEquals(0xffffffffL, rows.get(0).getHandle());
        assertEquals(2L, rows.get(1).getHandle());
        assertTrue(ActiveWindows.decode(new byte[4], Collections.emptyList()).isEmpty());
    }
}
