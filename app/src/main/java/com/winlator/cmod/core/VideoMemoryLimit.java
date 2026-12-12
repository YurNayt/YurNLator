package com.winlator.cmod.core;

import android.content.Context;

import com.winlator.cmod.R;

import java.text.NumberFormat;

public final class VideoMemoryLimit {
    public static final int STEP_MIB = 512;
    public static final int MAX_MIB = 16 * 1024;
    public static final int LAST_STEP = MAX_MIB / STEP_MIB;

    private VideoMemoryLimit() {}

    public static int sliderValue(String saved) {
        return parse(saved, 0, MAX_MIB);
    }

    public static int parse(String saved, int fallback, int maximum) {
        if (saved == null) return fallback;
        try {
            return Math.max(0, Math.min(Integer.parseInt(saved.trim()), maximum));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public static String valueLabel(Context context, int mib) {
        return mib == 0 ? context.getString(R.string.l_video_memory_no_limit) : sizeLabel(context, mib);
    }

    public static String sizeLabel(Context context, int mib) {
        if (mib % STEP_MIB != 0) return context.getString(R.string.l_video_memory_mb, mib);
        NumberFormat format = NumberFormat.getNumberInstance(context.getResources().getConfiguration().getLocales().get(0));
        format.setMaximumFractionDigits(1);
        return context.getString(R.string.l_video_memory_gb, format.format(mib / 1024.0));
    }
}
