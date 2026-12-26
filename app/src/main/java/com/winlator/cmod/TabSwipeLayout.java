package com.winlator.cmod;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import java.util.function.IntFunction;

/** Let scrollable children (including the Compose cover pager) claim their gestures first. */
public final class TabSwipeLayout extends FrameLayout {
    private final int slop;
    private final float threshold;
    private float startX, startY;
    private boolean tracking;
    private IntFunction<Runnable> listener;

    public TabSwipeLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        threshold = 64f * getResources().getDisplayMetrics().density;
    }

    public void setOnSwipe(IntFunction<Runnable> listener) {
        this.listener = listener;
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallow) {
        if (disallow) tracking = false;
        super.requestDisallowInterceptTouchEvent(disallow);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // Keep receiving the gesture even on empty space between cards.
        return true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            startX = event.getX();
            startY = event.getY();
            tracking = startX > slop * 2 && startX < getWidth() - slop * 2;
        } else if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            tracking = false;
        }
        float dx = event.getX() - startX;
        float dy = event.getY() - startY;
        if (tracking && Math.abs(dy) > slop && Math.abs(dy) >= Math.abs(dx)) tracking = false;
        if (tracking && action == MotionEvent.ACTION_UP && listener != null
                && Math.abs(dx) >= threshold && Math.abs(dx) > 2 * Math.abs(dy)) {
            tracking = false;
            int direction = dx < 0 ? 1 : -1;
            Runnable navigate = listener.apply(getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -direction : direction);
            if (navigate == null) return super.dispatchTouchEvent(event);
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            navigate.run();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }
}
