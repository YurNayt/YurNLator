package com.winlator.cmod.session;

/** Aggregate only. Never write frame pixels to disk. */
final class FrameColors {
    private int count, red, black, sumR, sumG, sumB;

    void add(int argb) {
        int r = (argb >>> 16) & 255, g = (argb >>> 8) & 255, b = argb & 255;
        count++;
        sumR += r;
        sumG += g;
        sumB += b;
        if (r >= 160 && g <= 48 && b <= 48) red++;
        if (Math.max(r, Math.max(g, b)) <= 12) black++;
    }

    @Override public String toString() {
        if (count == 0) return "empty";
        return "meanRGB=" + sumR/count + "," + sumG/count + "," + sumB/count
                + " red=" + red*100/count + "% black=" + black*100/count + "%";
    }
}
