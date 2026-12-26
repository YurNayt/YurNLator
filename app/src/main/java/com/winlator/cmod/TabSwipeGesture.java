package com.winlator.cmod;

/** One horizontal navigation decision per gesture. Distances are in pixels. */
final class TabSwipeGesture {
    private final float slop, dragDistance, flickDistance, flickSpeed;
    private float startX, startY;
    private long startTime;
    private boolean tracking;

    TabSwipeGesture(int touchSlop, float density) {
        slop = touchSlop;
        dragDistance = Math.max(3 * slop, 44 * density);
        flickDistance = Math.max(2 * slop, 18 * density);
        flickSpeed = .4f * density; // 400 dp per second
    }

    void begin(float x, float y, long time, int width) {
        startX = x;
        startY = y;
        startTime = time;
        tracking = x > slop && x < width - slop;
    }

    void cancel() {
        tracking = false;
    }

    int direction(float x, float y, long time, boolean released) {
        if (!tracking) return 0;
        float dx = Math.abs(x - startX);
        float dy = Math.abs(y - startY);
        if (dy > slop && dy >= dx) {
            cancel();
            return 0;
        }
        if (dx <= dy * 1.35f) return 0;
        boolean flick = released && dx >= flickDistance && dx >= flickSpeed * Math.max(1L, time - startTime);
        if (dx < dragDistance && !flick) return 0;
        cancel();
        return x < startX ? 1 : -1;
    }
}
