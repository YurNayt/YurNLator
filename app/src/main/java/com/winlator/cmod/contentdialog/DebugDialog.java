package com.winlator.cmod.contentdialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ScrollView;
import com.winlator.cmod.ui.theme.AccentButtons;
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme;

import androidx.annotation.NonNull;

import com.winlator.cmod.R;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.UnitUtils;
import com.winlator.cmod.widget.LogView;
import com.winlator.cmod.xserver.OffscreenStats;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class DebugDialog extends ContentDialog implements Callback<String> {
    private final LogView logView;
    private static boolean paused = false;
    private BufferedWriter writer;
    private java.io.File sessionFile;

    public java.io.File getSessionFile() { return sessionFile; }
    private ScheduledExecutorService flusher;
    private int unflushed = 0;
    private long statsStart;
    private long lastFlushMs = 0;

    private static String summarize(String snapshot) {
        StringBuilder report = new StringBuilder(com.winlator.cmod.ui.UiStrings.get(R.string.diagnose_note));
        java.util.Map<String, Integer> groups = LogSummary.group(snapshot);
        if (groups.isEmpty()) return com.winlator.cmod.ui.UiStrings.get(R.string.diagnose_empty);
        for (java.util.Map.Entry<String, Integer> entry : groups.entrySet()) {
            String line = entry.getKey();
            int id;
            switch (LogSummary.classify(line)) {
                case DRIVER: id = R.string.diagnose_driver; break;
                case VRAM: id = R.string.diagnose_vram; break;
                case RAM: id = R.string.diagnose_ram; break;
                case DLL: id = R.string.diagnose_dll; break;
                case ARCH: id = R.string.diagnose_arch; break;
                case ACCESS: id = R.string.diagnose_access; break;
                case STORAGE: id = R.string.diagnose_storage; break;
                case CRASH: id = R.string.diagnose_crash; break;
                case VULKAN: id = R.string.diagnose_vulkan; break;
                case FILE: id = R.string.diagnose_file; break;
                default: id = R.string.diagnose_other;
            }
            report.append("\n\n").append(com.winlator.cmod.ui.UiStrings.get(id));
            if (entry.getValue() > 1) report.append(" ×").append(entry.getValue());
            report.append("\n").append(line.length() > 360 ? line.substring(0, 360) + "…" : line);
        }
        return report.toString();
    }

    private static void theme(ContentDialog dialog) {
        Context c = dialog.getContext();
        AccentButtons.card(dialog.getContentView());
        TextView title = dialog.findViewById(R.id.TVTitle);
        title.setTextColor(WinlatorLegacyTheme.onSurface(c));
        android.widget.ImageView icon = dialog.findViewById(R.id.IVIcon);
        icon.setColorFilter(WinlatorLegacyTheme.primary(c));
        TextView ok = dialog.findViewById(R.id.BTConfirm);
        TextView cancel = dialog.findViewById(R.id.BTCancel);
        ok.setBackgroundTintList(null);
        cancel.setBackgroundTintList(null);
        AccentButtons.filled(ok);
        AccentButtons.outlined(cancel);
        ok.setAllCaps(false);
        cancel.setAllCaps(false);
    }

    private void showReport(String report) {
        Context c = getContext();
        ContentDialog dialog = new ContentDialog(c);
        dialog.setTitle(com.winlator.cmod.ui.UiStrings.get(R.string.diagnose_title));
        dialog.setIcon(R.drawable.icon_debug);
        theme(dialog);
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        android.widget.FrameLayout frame = dialog.findViewById(R.id.FrameLayout);
        frame.setVisibility(View.VISIBLE);
        ScrollView scroll = new ScrollView(c);
        TextView body = new TextView(c);
        body.setText(report);
        body.setTextIsSelectable(true);
        body.setTextColor(WinlatorLegacyTheme.onSurface(c));
        body.setTextSize(15);
        body.setLineSpacing(0, 1.15f);
        int pad = (int)UnitUtils.dpToPx(12);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        frame.addView(scroll, logView.getWidth(), logView.getHeight());
        dialog.show();
    }

    public DebugDialog(@NonNull Context context) {
        super(context, R.layout.debug_dialog);
        setIcon(R.drawable.icon_debug);
        setTitle(context.getString(R.string.logs));
        theme(this);
        logView = findViewById(R.id.LogView);
        
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        logView.getLayoutParams().width = (int)(dm.widthPixels * 0.86f);
        logView.getLayoutParams().height = (int)(dm.heightPixels * (dm.widthPixels > dm.heightPixels ? 0.58f : 0.62f));

        logView.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable panel = new android.graphics.drawable.GradientDrawable();
        panel.setColor(WinlatorLegacyTheme.background(context));
        panel.setCornerRadius(WinlatorLegacyTheme.cornerRadiusPx(context));
        logView.setBackground(panel);

        LinearLayout llBottomBarPanel = findViewById(R.id.LLBottomBarPanel);
        llBottomBarPanel.setVisibility(View.VISIBLE);

        View toolbarView = LayoutInflater.from(context).inflate(R.layout.debug_toolbar, llBottomBarPanel, false);
        android.widget.Button explain = new android.widget.Button(context);
        explain.setText(com.winlator.cmod.ui.UiStrings.get(R.string.diagnose_title));
        explain.setAllCaps(false);
        explain.setTextSize(14);
        explain.setBackgroundTintList(null);
        AccentButtons.filled(explain);
        int pad = (int)UnitUtils.dpToPx(12);
        explain.setPadding(pad, 0, pad, 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int)UnitUtils.dpToPx(40));
        params.setMarginEnd((int)UnitUtils.dpToPx(8));
        ((LinearLayout) toolbarView).addView(explain, 0, params);
        explain.setOnClickListener(v -> {
            explain.setEnabled(false);
            new Thread(() -> {
                String report = summarize(logView.getText(96000));
                explain.post(() -> {
                    explain.setEnabled(true);
                    if (!isShowing() || !explain.isAttachedToWindow()) return;
                    showReport(report);
                });
            }, "LogSummary").start();
        });
        for (int id : new int[]{R.id.BTCopy, R.id.BTClear, R.id.BTPause})
            com.winlator.cmod.ui.theme.AccentButtons.square((ImageButton) toolbarView.findViewById(id));
        if (getPaused()) ((ImageButton) toolbarView.findViewById(R.id.BTPause)).setImageResource(R.drawable.ui_ic_m_play);
        toolbarView.findViewById(R.id.BTCopy).setOnClickListener((v) -> {
            String text = logView.getText(900_000);
            android.content.ClipboardManager cm = (android.content.ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !text.isEmpty()) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("YurNLator log", text));
                android.widget.Toast.makeText(context, com.winlator.cmod.ui.UiStrings.get(R.string.l_log_copied, logView.getLineCount()), android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        toolbarView.findViewById(R.id.BTClear).setOnClickListener((v) -> logView.clear());
        toolbarView.findViewById(R.id.BTPause).setOnClickListener((v) -> {
            setPaused(!paused);
            ((ImageButton)v).setImageResource(getPaused() ? R.drawable.ui_ic_m_play : R.drawable.ui_ic_m_pause);
        });
        android.widget.HorizontalScrollView actions = new android.widget.HorizontalScrollView(context);
        actions.setHorizontalScrollBarEnabled(false);
        actions.addView(toolbarView);
        llBottomBarPanel.addView(actions);
        try {
            java.io.File file = LogView.getLogFile(context);
            writer = new BufferedWriter(new FileWriter(file));
            sessionFile = file;
            OffscreenStats.drain(); // Discard counters from an earlier session without logging.
            statsStart = android.os.SystemClock.elapsedRealtime();
            // The tail (what the game printed before it closed) reaches the file within 0.5 s.
            flusher = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "LogFlush"); t.setDaemon(true); return t;
            });
            flusher.scheduleWithFixedDelay(this::flushLog, 500, 500, TimeUnit.MILLISECONDS);
        }
        catch (IOException e) {
            android.util.Log.w("DebugDialog", "Could not open session log file", e);
        }
    }

    @Override
    public synchronized void call(final String line) {
        if (!getPaused()) logView.append(line+"\n");
        if (writer == null) return;
        try {
            writer.write(line + "\n");
            // Flushing every line made heavy logs (+relay) crawl; flush in batches and often enough
            // that a crash loses at most a fraction of a second.
            long now = android.os.SystemClock.uptimeMillis();
            if (++unflushed >= 256 || now - lastFlushMs > 300) {
                writer.flush();
                unflushed = 0;
                lastFlushMs = now;
            }
        }
        catch (IOException e) {
            android.util.Log.w("DebugDialog", "Could not write session log", e);
            closeLog();
        }
    }
    
    private void writeFrameStats(boolean closing) throws IOException {
        long now = android.os.SystemClock.elapsedRealtime();
        long interval = now - statsStart;
        if (!closing && interval < 5000) return;
        statsStart = now;
        String stats = OffscreenStats.drain();
        if (stats == null) return;
        String line = stats + " (" + interval + " ms)";
        if (!getPaused()) logView.append(line);
        writer.write(line + "\n");
    }

    private synchronized void flushLog() {
        if (writer == null) return;
        try {
            writeFrameStats(false);
            writer.flush();
        } catch (IOException e) {
            android.util.Log.w("DebugDialog", "Could not flush session log", e);
            closeLog();
        }
    }

    public synchronized void closeLog() {
        if (flusher != null) flusher.shutdown();
        if (writer == null) return;
        try (BufferedWriter closing = writer) {
            writeFrameStats(true);
        } catch (IOException e) {
            android.util.Log.w("DebugDialog", "Could not close session log", e);
        } finally {
            writer = null;
        }
    }

    public static void setPaused(boolean cond) {
        paused = cond;
    }
    
    public static boolean getPaused() {
        return paused;
    }
}
