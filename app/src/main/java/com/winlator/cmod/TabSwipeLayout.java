package com.winlator.cmod;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import java.util.function.IntFunction;

/** Let scrollable children (including the Compose cover pager) claim their gestures first. */
public final class TabSwipeLayout extends FrameLayout {
    private final TabSwipeGesture gesture;
    private boolean switched;
    private IntFunction<Runnable> listener;

    public TabSwipeLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        gesture = new TabSwipeGesture(ViewConfiguration.get(context).getScaledTouchSlop(),
                getResources().getDisplayMetrics().density);
    }

    public void setOnSwipe(IntFunction<Runnable> listener) {
        this.listener = listener;
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallow) {
        if (disallow) gesture.cancel();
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
            switched = false;
            gesture.begin(event.getX(), event.getY(), event.getEventTime(), getWidth());
        } else if (switched) {
            // The new tab must not receive the tail of the previous tab's gesture.
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) gesture.cancel();
        boolean released = action == MotionEvent.ACTION_UP;
        if (!released && action != MotionEvent.ACTION_MOVE) return super.dispatchTouchEvent(event);

        // A pager, slider or scrolling list can claim this very MOVE via requestDisallowIntercept.
        boolean handled = !released && super.dispatchTouchEvent(event);
        int direction = gesture.direction(event.getX(), event.getY(), event.getEventTime(), released);
        if (direction != 0 && listener != null) {
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) direction = -direction;
            Runnable navigate = listener.apply(direction);
            if (navigate != null) {
                switched = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                navigate.run();
                return true;
            }
        }
        return released ? super.dispatchTouchEvent(event) : handled;
    }
}
