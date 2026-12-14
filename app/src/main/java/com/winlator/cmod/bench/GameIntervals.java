package com.winlator.cmod.bench;

/** Only direct frame callbacks count. Never interpolate timing from aggregate FPS. */
public final class GameIntervals {
    private final int[] histogram = new int[1501];
    private long previous;
    private int count, over50, over100, over250;
    private double worst;

    public synchronized void frame(long now) {
        long elapsed = now - previous;
        boolean first = previous == 0;
        previous = now;
        if (first || elapsed <= 0 || elapsed > 1500000000L) return;
        double ms = elapsed / 1e6;
        histogram[(int) Math.round(ms)]++;
        count++;
        if (ms > 50) over50++;
        if (ms > 100) over100++;
        if (ms > 250) over250++;
        worst = Math.max(worst, ms);
    }

    private int percentile(int p) {
        int left = (int) Math.ceil(count * p / 100.0);
        for (int i = 0; i < histogram.length; i++) if ((left -= histogram[i]) <= 0) return i;
        return 0;
    }

    public synchronized double[] snapshot(double avg, double low1, double low01, double frames, double seconds) {
        return new double[]{avg, low1, low01, frames, seconds, count, percentile(95), percentile(99),
                over50, over100, over250, worst};
    }
}
