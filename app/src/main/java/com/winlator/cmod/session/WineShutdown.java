package com.winlator.cmod.session;

import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Bannerlator's fresh-launch sweep, restricted to this app's Wine guests under the session lease. */
public final class WineShutdown {
    private static final String TAG = "WineShutdown";
    private WineShutdown() {}

    private static boolean guest(int pid, String root) {
        if (pid <= 1 || pid == Process.myPid()) return false;
        String dir = "/proc/" + pid;
        try {
            if (Os.stat(dir).st_uid != Process.myUid()) return false;
            String exe;
            try { exe = Os.readlink(dir + "/exe"); }
            catch (ErrnoException hidden) { exe = ""; }
            try (FileInputStream in = new FileInputStream(dir + "/cmdline")) {
                byte[] bytes = new byte[1024];
                int n = in.read(bytes);
                if (n <= 0) return false;
                int end = 0;
                while (end < n && bytes[end] != 0) end++;
                int next = Math.min(end + 1, n);
                int last = next;
                while (last < n && bytes[last] != 0) last++;
                return WineProcessIdentity.matches(exe, new String(bytes, 0, end, StandardCharsets.UTF_8),
                        new String(bytes, next, last - next, StandardCharsets.UTF_8), root);
            }
        } catch (ErrnoException | IOException | SecurityException gone) {
            return false;
        }
    }

    private static List<Integer> guests(String root) {
        List<Integer> result = new ArrayList<>();
        String[] entries = new File("/proc").list();
        if (entries != null) for (String entry : entries) {
            if (!Character.isDigit(entry.charAt(0))) continue;
            try {
                int pid = Integer.parseInt(entry);
                if (guest(pid, root)) result.add(pid);
            } catch (NumberFormatException ignored) {}
        }
        return result;
    }

    private static void signal(List<Integer> pids, String root, int signal) {
        for (int pid : pids) {
            if (!guest(pid, root)) continue;
            try { Os.kill(pid, signal); }
            catch (ErrnoException gone) { Log.d(TAG, "Wine process already gone: " + pid); }
        }
    }

    private static String rootPath(File root) {
        try { return root.getCanonicalPath(); }
        catch (IOException ignored) { return root.getAbsolutePath(); }
    }

    public static boolean waitForExit(File imageRoot, long timeoutMs) throws InterruptedException {
        String root = rootPath(imageRoot);
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!guests(root).isEmpty()) {
            if (SystemClock.elapsedRealtime() >= deadline) return false;
            Thread.sleep(100);
        }
        return true;
    }

    /** Worker thread only. Resume stopped guests so that they can handle SIGTERM and flush Wine state. */
    public static boolean sweep(File imageRoot, long graceMs) throws InterruptedException {
        String root = rootPath(imageRoot);
        List<Integer> remaining = guests(root);
        if (remaining.isEmpty()) return true;
        Log.i(TAG, "Stopping " + remaining.size() + " Wine processes");
        signal(remaining, root, OsConstants.SIGTERM);
        signal(remaining, root, OsConstants.SIGCONT);
        if (waitForExit(imageRoot, graceMs)) return true;
        signal(guests(root), root, OsConstants.SIGKILL);
        return waitForExit(imageRoot, 500);
    }
}
