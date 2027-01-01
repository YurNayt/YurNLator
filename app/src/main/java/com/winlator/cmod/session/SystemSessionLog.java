package com.winlator.cmod.session;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import com.winlator.cmod.widget.LogView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.io.IOException;

/** Captures Android messages for the app, with a bounded set of files in the logs folder. */
public final class SystemSessionLog {
    private static final String TAG = "YurNLatorLogcat";

    private SystemSessionLog() {}

    private static String sinceNow() {
        return new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)
                .format(new java.util.Date());
    }

    /** Capture only this UID's Mesa and fence diagnostics, even if verbose Wine logs rotate. */
    public static java.lang.Process startPanvk(File file) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null;
        try {
            String since = sinceNow();
            java.lang.Process capture = new ProcessBuilder("/system/bin/logcat", "-v", "threadtime", "-T", since,
                    "--uid=" + Process.myUid(), "-f", file.getAbsolutePath(), "-r", "1024", "-n", "1",
                    "MESA:I", "GED:E", "*:S")
                    .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
            // logcat -f may terminate with the final page still buffered.
            // Re-read just the errors for this UID and session after it exits.
            Thread recovery = new Thread(() -> {
                java.lang.Process dump = null;
                try {
                    capture.waitFor();
                    dump = new ProcessBuilder("/system/bin/logcat", "-v", "threadtime", "-d", "-T", since,
                            "--uid=" + Process.myUid(), "MESA:E", "GED:E", "*:S")
                            .redirectErrorStream(true).start();
                    try (BufferedReader input = new BufferedReader(
                            new InputStreamReader(dump.getInputStream(), StandardCharsets.UTF_8))) {
                        PanvkLogTail.recover(file, input);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "PanVK log tail unavailable", e);
                } finally {
                    if (dump != null) dump.destroy();
                }
            }, "PanvkLogTail");
            recovery.setDaemon(true);
            recovery.start();
            return capture;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "PanVK logcat unavailable", e);
            return null;
        }
    }

    /** Keep X++ timing next to the launch settings without enabling full system logs. */
    public static java.lang.Process startXplus(java.util.function.Consumer<String> log) {
        try {
            String since = sinceNow();
            java.lang.Process capture = new ProcessBuilder("/system/bin/logcat", "-v", "raw", "-T", since,
                    "--pid=" + Process.myPid(), "LudashiX11:I", "Winlator_NativeX11:I", "*:S")
                    .redirectErrorStream(true).start();
            Thread reader = new Thread(() -> {
                try (BufferedReader input = new BufferedReader(
                        new InputStreamReader(capture.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = input.readLine()) != null)
                        if (line.startsWith("X11")) log.accept("[X++] " + line);
                } catch (IOException e) {
                    if (capture.isAlive()) Log.w(TAG, "X++ metrics unavailable", e);
                } finally {
                    capture.destroy();
                }
            }, "XplusMetrics");
            reader.setDaemon(true);
            reader.start();
            return capture;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "X++ logcat unavailable", e);
            return null;
        }
    }

    public static java.lang.Process start(Context context, String level) {
        try {
            File file = new File(LogView.getLogsDirectory(context),
                    "logcat-" + context.getPackageName() + ".txt");
            String appFilter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? "--uid=" + Process.myUid()
                    : "--pid=" + Process.myPid();
            java.lang.Process reader = new ProcessBuilder(
                    "/system/bin/logcat", "-b", "all", "-v", "threadtime", "-T", "1", appFilter,
                    "-f", file.getAbsolutePath(), "-r", "2048", "-n", "2", "*:" + level)
                    .redirectErrorStream(true)
                    .redirectOutput(new File("/dev/null"))
                    .start();
            Log.i(TAG, "Started session logcat for PID " + Process.myPid());
            return reader;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not start session logcat", e);
            return null;
        }
    }
}
