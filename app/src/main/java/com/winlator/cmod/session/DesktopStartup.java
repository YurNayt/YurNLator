package com.winlator.cmod.session;

/** One recovery attempt for a plain desktop that exits before showing its first frame. */
public final class DesktopStartup {
    private volatile boolean displayed;
    private boolean retried;

    public void displayed() { displayed = true; }

    public synchronized boolean failedBeforeDisplay() { return retried && !displayed; }

    public boolean pending() { return !displayed; }

    public synchronized boolean claimRetry(String guest, boolean customCommand, long elapsedMs) {
        if (displayed || retried || customCommand || elapsedMs < 0 || elapsedMs >= 8000 ||
                !guest.endsWith(" winhandler.exe \"wfm.exe\"")) return false;
        retried = true;
        return true;
    }
}
