package com.winlator.cmod.session;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

public class ContainerPreparationLocksTest {
    @Test public void sameContainerWaitsUntilFirstLeaseCloses() throws Exception {
        final int id = 71001;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch acquired = new CountDownLatch(1);
        try (ContainerPreparationLocks.Lease first = ContainerPreparationLocks.acquire(id)) {
            Future<?> second = executor.submit(() -> {
                waiting.countDown();
                try (ContainerPreparationLocks.Lease ignored = ContainerPreparationLocks.acquire(id)) {
                    acquired.countDown();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(waiting.await(2, TimeUnit.SECONDS));
            assertFalse(acquired.await(100, TimeUnit.MILLISECONDS));
            first.close();
            assertTrue(acquired.await(2, TimeUnit.SECONDS));
            second.get(2, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test public void differentContainersCanAcquireIndependently() throws Exception {
        try (ContainerPreparationLocks.Lease first = ContainerPreparationLocks.acquire(71002);
             ContainerPreparationLocks.Lease second = ContainerPreparationLocks.acquire(71003)) {
            assertNotNull(first);
            assertNotNull(second);
        }
    }

    @Test public void exceptionReleasesLease() throws Exception {
        final int id = 71004;
        try {
            try (ContainerPreparationLocks.Lease ignored = ContainerPreparationLocks.acquire(id)) {
                throw new IllegalStateException("test");
            }
        } catch (IllegalStateException expected) {
            // try-with-resources must release the per-container lock.
        }
        try (ContainerPreparationLocks.Lease acquired = ContainerPreparationLocks.acquire(id)) {
            assertNotNull(acquired);
        }
    }

    @Test public void interruptedWaiterExitsAndDoesNotLeakLockReference() throws Exception {
        final int id = 71005;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch waiting = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        CountDownLatch interruptionHandled = new CountDownLatch(1);
        try (ContainerPreparationLocks.Lease held = ContainerPreparationLocks.acquire(id)) {
            Future<?> waiter = executor.submit(() -> {
                waiting.countDown();
                try (ContainerPreparationLocks.Lease ignored = ContainerPreparationLocks.acquire(id)) {
                    fail("Interrupted waiter must not acquire");
                } catch (InterruptedException expected) {
                    interrupted.set(true);
                    interruptionHandled.countDown();
                }
            });
            assertTrue(waiting.await(2, TimeUnit.SECONDS));
            waiter.cancel(true);
            try { waiter.get(2, TimeUnit.SECONDS); } catch (java.util.concurrent.CancellationException expected) {}
            assertTrue(interruptionHandled.await(2, TimeUnit.SECONDS));
            assertTrue(interrupted.get());
        } finally {
            executor.shutdownNow();
        }
        try (ContainerPreparationLocks.Lease acquired = ContainerPreparationLocks.acquire(id)) {
            assertNotNull(acquired);
        }
    }

    @Test public void completedIdsDoNotLeaveLockEntriesBehind() throws Exception {
        int before = ContainerPreparationLocks.trackedLockCount();
        for (int id = 72000; id < 72100; id++) {
            try (ContainerPreparationLocks.Lease ignored = ContainerPreparationLocks.acquire(id)) {
                // Exercise creation and release for many distinct container IDs.
            }
        }
        assertEquals(before, ContainerPreparationLocks.trackedLockCount());
    }
}
