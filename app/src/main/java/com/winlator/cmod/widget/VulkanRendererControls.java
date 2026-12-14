package com.winlator.cmod.widget;

public interface VulkanRendererControls extends ScreenEffects {
    void setStretchMode(int mode);
    void setFpsLimit(int fps);
    void setFrameGenerationEngine(String engine);
    String getFrameGenerationEngine();
    void setFrameGenerationConfig(boolean enabled, String cachePath, int multiplier,
                                  int targetRate, int flowScalePercent, float refreshRate);
    boolean setFrameGenerationEnabled(boolean enabled);
    void setFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent);
    int getFrameGenerationMultiplier();
    int getFrameGenerationTargetRate();
    int getFrameGenerationFlowScale();
    boolean isFrameGenerationEnabled();
    boolean isFrameGenerationRequested();
    long getGeneratedFrameCount();
    void setOnFrameGenerationStateChangedListener(Runnable listener);
}
