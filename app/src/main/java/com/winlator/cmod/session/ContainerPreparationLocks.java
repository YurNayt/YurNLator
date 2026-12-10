package com.winlator.cmod.session;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** Serializes prefix preparation per container without retaining idle lock objects. */
public final class ContainerPreparationLocks {
    private static final ConcurrentHashMap<Integer, LockEntry> LOCKS = new ConcurrentHashMap<>();

    private static final class LockEntry {
        final ReentrantLock lock = new ReentrantLock();
        int references;
    }

    private ContainerPreparationLocks() {}

    public static Lease acquire(int containerId) throws InterruptedException {
        LockEntry entry = LOCKS.compute(containerId, (id, current) -> {
            LockEntry value = current != null ? current : new LockEntry();
            value.references++;
            return value;
        });
        try {
            entry.lock.lockInterruptibly();
            return new Lease(containerId, entry);
        } catch (InterruptedException e) {
            releaseReference(containerId, entry);
            throw e;
        }
    }

    private static void releaseReference(int containerId, LockEntry entry) {
        LOCKS.computeIfPresent(containerId, (id, current) -> {
            if (current != entry) return current;
            current.references--;
            return current.references == 0 ? null : current;
        });
    }

    static int trackedLockCount() {
        return LOCKS.size();
    }

    public static final class Lease implements AutoCloseable {
        private final int containerId;
        private final LockEntry entry;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(int containerId, LockEntry entry) {
            this.containerId = containerId;
            this.entry = entry;
        }

        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            try {
                entry.lock.unlock();
            } finally {
                releaseReference(containerId, entry);
            }
        }
    }
}
