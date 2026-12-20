package com.winlator.cmod.session;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import com.winlator.cmod.widget.LogView;

import java.io.File;
import java.io.IOException;

/** Captures Android messages for the app, with a bounded set of files in the logs folder. */
public final class SystemSessionLog {
    private static final String TAG = "YurNLatorLogcat";

    private SystemSessionLog() {}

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
