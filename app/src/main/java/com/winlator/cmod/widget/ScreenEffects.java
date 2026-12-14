package com.winlator.cmod.widget;

/** Vulkan controls available on both the Java and native X servers. */
public interface ScreenEffects {
    void setFilterMode(int mode);
    void setPostFXMode(int mode);
    void setSharpness(float sharpness);
}
