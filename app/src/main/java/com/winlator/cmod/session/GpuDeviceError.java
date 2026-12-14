package com.winlator.cmod.session;

import java.util.regex.Pattern;

/** Device loss reported by Vulkan, DXGI, Wine or YurNBench. */
public final class GpuDeviceError {
    public static final String STATUS = "gpu_device_error";

    private static final Pattern DEVICE_ERROR = Pattern.compile(
            "\\b(?:(?:VK_ERROR_|DXGI_ERROR_|D3DERR_)?DEVICE_(?:LOST|REMOVED)|D3DERR_DEVICELOST"
                    + "|(?:GPU|D3D11|D3D12|DXGI|Vulkan) device (?:lost|removed)"
                    + "|0x(?:887a0005|88760868))\\b", Pattern.CASE_INSENSITIVE);

    private GpuDeviceError() {}

    public static boolean matches(String message) {
        return message != null && DEVICE_ERROR.matcher(message).find();
    }
}
