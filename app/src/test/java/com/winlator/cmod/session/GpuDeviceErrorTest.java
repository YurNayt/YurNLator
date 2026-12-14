package com.winlator.cmod.session;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GpuDeviceErrorTest {
    @Test
    public void recognizesDeviceLossFromTheGuestAndRenderers() {
        assertTrue(GpuDeviceError.matches("err: DxvkSubmissionQueue: VK_ERROR_DEVICE_LOST"));
        assertTrue(GpuDeviceError.matches("DXGI_ERROR_DEVICE_REMOVED"));
        assertTrue(GpuDeviceError.matches("Present returned DEVICE_REMOVED"));
        assertTrue(GpuDeviceError.matches("D3D12 device removed 0x887a0006 (mix, frame 28, GPU 10%, CPU 0%)"));
        assertTrue(GpuDeviceError.matches("DX12 Present 0x887A0005 (gpu, frame 28)"));
        assertTrue(GpuDeviceError.matches("HRESULT 0x88760868"));
    }

    @Test
    public void leavesOtherErrorsToTheNormalSessionAndQueueHandlers() {
        assertFalse(GpuDeviceError.matches(null));
        assertFalse(GpuDeviceError.matches("VK_ERROR_SURFACE_LOST_KHR"));
        assertFalse(GpuDeviceError.matches("DX12 GPU completion wait 0x80070102"));
        assertFalse(GpuDeviceError.matches("DX12 Present 0x887a0001"));
        assertFalse(GpuDeviceError.matches("ID3D12Device_GetDeviceRemovedReason returned S_OK"));
    }
}
