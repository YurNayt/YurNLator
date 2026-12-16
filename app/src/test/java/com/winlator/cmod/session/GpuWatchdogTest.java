package com.winlator.cmod.session;

import org.junit.Test;
import static org.junit.Assert.*;

public class GpuWatchdogTest {
    @Test public void onlyOneContinuousCallTimesOut() {
        GpuWatchdog.Stall stall = new GpuWatchdog.Stall();
        stall.resume(true);
        assertFalse(stall.timedOut(257, 100));
        assertFalse(stall.timedOut(257, 10099));
        assertTrue(stall.timedOut(257, 10100));
        assertFalse(stall.timedOut(513, 10500)); // Same operation, different invocation.
        assertFalse(stall.timedOut(0, 11500));
        assertFalse(stall.timedOut(0, 120000));
    }

    @Test public void pauseResetsDeadlineEvenBetweenSamples() {
        GpuWatchdog.Stall stall = new GpuWatchdog.Stall();
        stall.resume(true);
        assertFalse(stall.timedOut(259, 1));
        stall.resume(false);
        stall.resume(true);
        assertFalse(stall.timedOut(259, 65000));
        stall.resume(false);
        assertFalse(stall.timedOut(259, 90000));
        assertFalse(stall.timedOut(259, 180000));
    }

    @Test public void dxvkRequiresAnActualDeviceLossCode() {
        String prefix = "err: DxvkSubmissionQueue: Command submission failed: ";
        assertFalse(GpuDeviceError.matches(prefix));
        assertFalse(GpuDeviceError.matches(prefix + "VK_TIMEOUT"));
        assertTrue(GpuDeviceError.matches(prefix + "VK_ERROR_DEVICE_LOST"));
        assertTrue(GpuDeviceError.matches("err: Presenter: Failed to wait for WSI fence: VK_ERROR_DEVICE_LOST"));
    }
}
