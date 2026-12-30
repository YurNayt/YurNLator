package com.winlator.cmod.session;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;

/**
 * X11, Wayland and the separate VR process share xuser, input files and Wine sockets.
 * Only the owner may sweep old guests. A process death releases the OS lock automatically.
 */
public final class WineSessionLease implements AutoCloseable {
    private static WineSessionLease owner;
    private final FileChannel channel;
    private boolean closing;

    public void markClosing() {
        synchronized (WineSessionLease.class) { closing = true; }
    }

    public static synchronized boolean isClosing() {
        return owner != null && owner.closing;
    }

    private WineSessionLease(FileChannel channel) { this.channel = channel; }

    public static synchronized WineSessionLease acquire(File filesDir) throws IOException {
        if (owner != null) return null;
        FileChannel channel = FileChannel.open(new File(filesDir, "wine-session.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (channel.tryLock() == null) return null;
            owner = new WineSessionLease(channel);
            return owner;
        } finally {
            if (owner == null) channel.close();
        }
    }

    @Override public void close() {
        synchronized (WineSessionLease.class) {
            if (owner != this) return;
            try { channel.close(); } catch (IOException ignored) {}
            owner = null;
        }
    }
}
