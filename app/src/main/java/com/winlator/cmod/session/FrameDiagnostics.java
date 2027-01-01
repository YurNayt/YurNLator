package com.winlator.cmod.session;

import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;

import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.widget.NativeX11View;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.xserver.Drawable;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;

/** Opt-in, per session. Surface samples and X11 presents are independent, not frame-locked. */
public final class FrameDiagnostics implements Runnable {
    public static final String SETTING = "YDC_FRAME_COLORS";
    private static final long PERIOD_MS = 3000;
    private final XServerRendererView view;
    private final Consumer<String> log;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final long start = SystemClock.elapsedRealtime();
    private volatile boolean closed;
    private long nextInput;
    private int imports;

    public FrameDiagnostics(XServerRendererView view, Consumer<String> log) {
        this.view = view;
        this.log = log;
        main.postDelayed(this, PERIOD_MS);
    }

    // Called on the container preparation thread, after the driver and wrapper are resolved.
    public void configuration(EnvVars env, String format, boolean swap, String mode) {
        String backend = view instanceof NativeX11View ? "NativeX11/" + ((NativeX11View)view).getBackendName()
                : view.getClass().getSimpleName();
        write("package=" + view.getContext().getPackageName() + " backend=" + backend
                + " rendererDriver=" + view.resolvedRendererDriver + " surfaceFormat=" + format
                + " swapRB=" + swap + " presentMode=" + mode);
        StringBuilder wrapper = new StringBuilder("guest");
        for (String key : new String[]{"WRAPPER_SURFACE_FORMAT", "WRAPPER_RESOURCE_TYPE", "WRAPPER_EMULATE_BCN",
                "WRAPPER_MAX_IMAGE_COUNT", "MESA_VK_WSI_PRESENT_MODE", "MESA_VK_WSI_DEBUG", "WRAPPER_DEVICE_NAME"}) {
            if (env.has(key)) wrapper.append(' ').append(key).append('=').append(env.get(key));
        }
        write(wrapper.toString());
        String name = env.get("ADRENOTOOLS_DRIVER_NAME");
        if (name.isEmpty()) return;
        File root = new File(view.getContext().getFilesDir(), "contents/adrenotools");
        File file = new File(env.get("ADRENOTOOLS_DRIVER_PATH"), name);
        try {
            if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + "/") || !file.isFile()) return;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileInputStream stream = new FileInputStream(file)) {
                byte[] block = new byte[65536];
                for (int n; (n = stream.read(block)) > 0; ) digest.update(block, 0, n);
            }
            write("guestDriver=" + file.getParentFile().getName() + "/" + name
                    + " sha256=" + String.format("%064x", new java.math.BigInteger(1, digest.digest())));
        } catch (IOException | NoSuchAlgorithmException | SecurityException error) {
            write("guest driver fingerprint unavailable");
        }
    }

    public void close() {
        closed = true;
        main.removeCallbacks(this);
    }

    private void write(String message) {
        if (!closed) log.accept("[FrameColors +" + (SystemClock.elapsedRealtime() - start) + "ms] " + message);
    }

    public void imported(int window, int pixmap, GPUImage image, int width, int height) {
        if (image.getHardwareBufferPtr() == 0 || ++imports <= 16)
            write("DRI3 window=" + window + " pixmap=" + pixmap + " " + width + "x" + height
                    + " format=" + image.format + " stride=" + image.getStride()
                    + " valid=" + (image.getHardwareBufferPtr() != 0));
    }

    // Sample before PresentComplete/Idle. The guest may reuse this image after Idle.
    public synchronized void present(Drawable drawable, int window, int pixmap, int serial, boolean visible) {
        long now = SystemClock.elapsedRealtime();
        if (closed || now < nextInput || drawable.width < 128 || drawable.height < 128) return;
        nextInput = now + PERIOD_MS;
        String label = "X11 window=" + window + " pixmap=" + pixmap + " serial=" + serial
                + " visible=" + visible + " direct=" + drawable.isDirectScanout()
                + " " + drawable.width + "x" + drawable.height + " format=" + drawable.format;
        GPUImage image = drawable.getGPUImage();
        if (!drawable.isDirectScanout() || image == null || Build.VERSION.SDK_INT < 29) {
            write(label + " input unavailable");
            return;
        }
        try (HardwareBuffer buffer = image.diagnosticBuffer()) {
            if (buffer == null) {
                write(label + " missing AHB");
                return;
            }
            long usage = buffer.getUsage();
            label += " AHB=" + buffer.getWidth() + "x" + buffer.getHeight() + " usage=0x" + Long.toHexString(usage);
            if ((usage & HardwareBuffer.USAGE_PROTECTED_CONTENT) != 0
                    || (usage & HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE) == 0
                    || (long)buffer.getWidth() * buffer.getHeight() > 4194304) {
                write(label + " readback skipped");
                return;
            }
            Bitmap gpu = Bitmap.wrapHardwareBuffer(buffer, null);
            if (gpu == null) {
                write(label + " unsupported AHB");
                return;
            }
            try {
                Bitmap cpu = gpu.copy(Bitmap.Config.ARGB_8888, false);
                if (cpu == null) write(label + " copy failed");
                else {
                    try { write(label + " " + colors(cpu)); }
                    finally { cpu.recycle(); }
                }
            } finally { gpu.recycle(); }
        } catch (RuntimeException | OutOfMemoryError error) {
            write(label + " readback failed " + error.getClass().getSimpleName());
        }
    }

    private static FrameColors colors(Bitmap bitmap) {
        FrameColors stats = new FrameColors();
        for (int y = 0; y < 9; y++)
            for (int x = 0; x < 16; x++)
                stats.add(bitmap.getPixel((2*x+1)*bitmap.getWidth()/32, (2*y+1)*bitmap.getHeight()/18));
        return stats;
    }

    @Override public void run() {
        if (closed) return;
        if (!view.getHolder().getSurface().isValid()) {
            write("surface unavailable");
            main.postDelayed(this, PERIOD_MS);
            return;
        }
        Bitmap sample = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(view, sample, status -> {
                try {
                    if (!closed) write("surface " + view.getWidth() + "x" + view.getHeight() + " "
                            + (status == PixelCopy.SUCCESS ? colors(sample) : "PixelCopy status=" + status));
                } finally {
                    sample.recycle();
                    if (!closed) main.postDelayed(this, PERIOD_MS);
                }
            }, main);
        } catch (RuntimeException error) {
            sample.recycle();
            write("PixelCopy failed " + error.getClass().getSimpleName());
            if (!closed) main.postDelayed(this, PERIOD_MS);
        }
    }
}
