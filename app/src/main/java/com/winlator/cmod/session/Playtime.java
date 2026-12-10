package com.winlator.cmod.session;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.winlator.cmod.container.Shortcut;

/** Tracks time in the foreground for the current library record. */
public final class Playtime {
    private static final long SAVE_INTERVAL_MS = 1000;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() { save(); handler.postDelayed(this, SAVE_INTERVAL_MS); }
    };
    private String recordId = "";
    private long since = -1;

    public Playtime(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setShortcut(Shortcut shortcut) {
        recordId = shortcut == null || shortcut.libraryRecordLocation() == null ? "" : shortcut.getRecordId();
    }

    /** Counting (again): from now, saved every second. */
    public void resume() {
        if (recordId.isEmpty()) return;
        since = SystemClock.elapsedRealtime();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, SAVE_INTERVAL_MS);
    }

    /** Saves what has run since the last save and stops counting. */
    public void pause() {
        save();
        since = -1;
        handler.removeCallbacks(tick);
    }

    public void save() {
        if (since < 0 || recordId.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        long played = Math.max(0, now - since);
        since = now;
        if (played > 0) RecordPlaytime.add(context, recordId, new RecordPlaytime.Stats(played, 0, 0));
    }

    public void countLaunch() {
        RecordPlaytime.add(context, recordId, new RecordPlaytime.Stats(0, 1, System.currentTimeMillis()));
    }
}
