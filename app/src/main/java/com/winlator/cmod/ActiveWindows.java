package com.winlator.cmod;

import android.graphics.Bitmap;

import com.winlator.cmod.ui.quickmenu.QmWindow;
import com.winlator.cmod.wayland.WaylandCompositor;
import com.winlator.cmod.xserver.Atom;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.XLock;
import com.winlator.cmod.xserver.XServer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import com.winlator.cmod.winhandler.ProcessInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One snapshot per expansion of the quick menu card. Called off the UI thread. */
final class ActiveWindows {
    static List<QmWindow> wayland() {
        List<QmWindow> windows = new ArrayList<>();
        boolean complete = WaylandCompositor.listWindows((title, exe, hwnd) ->
                windows.add(new QmWindow(title, exe.toLowerCase(Locale.ROOT), hwnd, null, null)));
        return complete ? windows : null;
    }

    static List<QmWindow> x11(XServer server) {
        if (server == null) return null;
        List<QmWindow> windows = new ArrayList<>();
        try (XLock ignored = server.lock(XServer.Lockable.WINDOW_MANAGER,
                XServer.Lockable.PIXMAP_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
            collect(server, server.windowManager.rootWindow, windows);
        }
        return windows;
    }

    private static void collect(XServer server, Window parent, List<QmWindow> result) {
        for (Window w : parent.getChildren()) {
            if (!w.attributes.isMapped()) {
                collect(server, w, result);
                continue;
            }
            Property netName = w.getProperty(Atom.getId("_NET_WM_NAME"));
            String title = netName == null ? "" : netName.toString();
            if (title.isEmpty()) title = w.getName();
            String exe = w.getClassName();
            String cls = exe.toLowerCase(Locale.ROOT);
            boolean shell = cls.contains("progman") || cls.contains("shell_traywnd")
                    || cls.equals("explorer.exe") || title.equalsIgnoreCase("Default - Wine desktop");
            // Wine also maps real fullscreen game windows with override_redirect.
            if (shell || (title.isEmpty() && exe.isEmpty())
                    || (w.attributes.isOverrideRedirect() && title.isEmpty() && handle(w) == 0 && !cls.endsWith(".exe"))
                    || w.getWidth() <= 1 || w.getHeight() <= 1 || !w.isInputOutput()) {
                collect(server, w, result);
                continue;
            }
            Bitmap icon = null;
            try {
                icon = server.pixmapManager.getWindowIcon(w);
            } catch (IndexOutOfBoundsException ignored) {
                // Incomplete WM_HINTS. The icon is optional.
            }
            result.add(new QmWindow(title, exe, handle(w), icon, preview(w.getContent())));
        }
    }

    /** Wine can keep its own list even when the display exposes only a desktop surface. */
    static List<QmWindow> wine(XServerDisplayActivity activity, List<ProcessInfo> processes) {
        if (activity.winHandler == null || activity.isPaused || activity.container == null) return null;
        File dir = new File(activity.container.getRootDir(), ".wine/drive_c/windows/temp");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        String base = "yw" + java.util.UUID.randomUUID().toString().substring(0, 12);
        File exe = new File(dir, base + ".exe"), output = new File(dir, base + ".win");
        try {
            try (InputStream input = activity.getAssets().open("yurnwindows.exe")) {
                Files.copy(input, exe.toPath());
            }
            activity.winHandler.exec("C:\\windows\\temp\\" + exe.getName());
            for (int i = 0; i < 50; i++) {
                Thread.sleep(60);
                long size = output.length();
                if (size < 4 || size > 1024 * 1024) continue;
                List<QmWindow> rows = decode(Files.readAllBytes(output.toPath()), processes);
                if (rows != null) return rows;
            }
        } catch (IOException e) {
            android.util.Log.w("ActiveWindows", "Wine window list unavailable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            output.delete();
            exe.delete();
        }
        return null;
    }

    /** A zero handle terminates a complete response. Never publish a partial file. */
    static List<QmWindow> decode(byte[] bytes, List<ProcessInfo> processes) {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        List<QmWindow> rows = new ArrayList<>();
        while (data.remaining() >= 4) {
            long hwnd = Integer.toUnsignedLong(data.getInt());
            if (hwnd == 0) return rows;
            if (data.remaining() < 8) return null;
            int pid = data.getInt(), length = data.getInt();
            if (length <= 0 || length > 511 || data.remaining() < length * 2) return null;
            String title = new String(bytes, data.position(), length * 2, StandardCharsets.UTF_16LE);
            data.position(data.position() + length * 2);
            String name = "";
            for (ProcessInfo p : processes) if (p.pid == pid) { name = p.name; break; }
            if (!title.equalsIgnoreCase("Program Manager") && !title.equalsIgnoreCase("Default - Wine desktop"))
                rows.add(new QmWindow(title, name, hwnd, null, null));
        }
        return null;
    }

    private static long handle(Window window) {
        Property p = window.getProperty(Atom.getId("_NET_WM_HWND"));
        if (p == null || p.data.limit() < 4) return 0;
        return p.data.limit() >= 8 ? window.getHandle() : Integer.toUnsignedLong(p.getInt(0));
    }

    private static Bitmap preview(Drawable d) {
        if (d == null || d.width <= 0 || d.height <= 0 || d.getGPUImage() != null) return null;
        // Only sample CPU-readable backing storage. Never change the renderer's scanout buffer.
        int stride = d.getStride();
        if (stride < d.width || d.backingAHB == 0) return null;
        float scale = Math.min(1f, Math.min(240f / d.width, 144f / d.height));
        int width = Math.max(1, Math.round(d.width * scale));
        int height = Math.max(1, Math.round(d.height * scale));
        int[] pixels = new int[width * height];
        long buffer = d.backingAHB;
        ByteBuffer data = d.lockBuffer(buffer);
        if (data == null) return null;
        try {
            if (data.capacity() < 4L * stride * d.height) return null;
            data.order(ByteOrder.LITTLE_ENDIAN);
            for (int y = 0; y < height; y++) {
                int row = y * d.height / height * stride;
                for (int x = 0; x < width; x++) {
                    int c = data.getInt((row + x * d.width / width) * 4);
                    if (d.format == Drawable.HAL_PIXEL_FORMAT_RGBA_8888)
                        c = ((c & 255) << 16) | (c & 0xff00) | ((c >> 16) & 255);
                    pixels[y * width + x] = c | 0xff000000;
                }
            }
        } finally {
            d.unlockBuffer(buffer);
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }
}
