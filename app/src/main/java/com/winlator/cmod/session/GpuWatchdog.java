package com.winlator.cmod.session;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

/** One instance per display activity. Never waits for the UI thread or a renderer mutex. */
public final class GpuWatchdog {
    private static final String[] CALLS = {"idle", "vkWaitForFences", "vkQueueSubmit",
            "vkQueuePresentKHR", "vkAcquireNextImageKHR", "vkDeviceWaitIdle", "vkGetFenceStatus"};
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private final Stall stall = new Stall();
    private volatile boolean closed;
    public interface Probe { long status(boolean reset); }
    public interface Failure { void report(String detail, boolean timeout); }
    private Probe probe;
    private String backend;
    private Thread poller;

    static final class Stall {
        private boolean resumed;
        private long token, since;

        synchronized void resume(boolean active) {
            resumed = active;
            token = 0;
        }

        synchronized boolean timedOut(long sample, long now) {
            if (!resumed || sample <= 0 || token != sample) {
                token = resumed ? sample : 0;
                since = now;
                return false;
            }
            return now - since >= 10_000;
        }
    }

    public void resume(boolean active) { stall.resume(active); }

    public synchronized void event(String detail) {
        if (!closed) append(detail);
    }

    private void append(String detail) {
        if (events.size() == 16) events.removeFirst();
        events.addLast(System.currentTimeMillis() + " " + detail.substring(0, Math.min(400, detail.length())));
    }

    public void save(File dir, String error) {
        String snapshot;
        synchronized (this) {
            append(error);
            snapshot = String.join("\n", events) + "\n";
        }
        try (FileOutputStream out = new FileOutputStream(new File(dir, "last-gpu-error.txt"))) {
            out.write(snapshot.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w("GpuWatchdog", "Cannot save GPU events", e);
        }
    }

    public String deviceError() {
        return probe != null && probe.status(false) == -1 ? backend + " Vulkan: VK_ERROR_DEVICE_LOST" : null;
    }

    public void start(String backend, Probe probe, Failure failure) {
        this.backend = backend;
        this.probe = probe;
        probe.status(true);
        event(backend + " monitoring started");
        poller = new Thread(() -> {
            long previous = 0;
            while (!closed) {
                long token = probe.status(false);
                if (token == -1) {
                    failure.report(backend + " Vulkan: VK_ERROR_DEVICE_LOST", false);
                    return;
                }
                if (token != previous && token > 0) event(backend + " " + CALLS[(int)(token & 255)]);
                previous = token;
                if (stall.timedOut(token, SystemClock.uptimeMillis()) && probe.status(false) == token) {
                    failure.report(backend + " Vulkan: " + CALLS[(int)(token & 255)] + " timeout (10 s)", true);
                    return;
                }
                try { Thread.sleep(200); }
                catch (InterruptedException stopped) { return; }
            }
        }, "GpuWatchdog");
        poller.start();
    }

    public void close() {
        closed = true;
        if (poller != null) poller.interrupt();
    }
}
