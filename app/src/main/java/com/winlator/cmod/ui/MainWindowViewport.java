package com.winlator.cmod.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/** Holds the library's viewport in place when the system moves or resizes it for the keyboard. */
public final class MainWindowViewport extends FrameLayout {
    private final int[] location = new int[2];
    private final Rect visibleFrame = new Rect();
    private final ViewTreeObserver.OnPreDrawListener positionListener = this::restoreTop;
    private int lockedWidth;
    private int lockedHeight;
    private int lockedTop;
    private float originalTranslation;

    public MainWindowViewport(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void lockForLibrarySearch() {
        if (lockedHeight > 0 || getWidth() == 0 || getHeight() == 0) return;
        lockedWidth = getWidth();
        lockedHeight = getHeight();
        originalTranslation = getTranslationY();
        getLocationOnScreen(location);
        lockedTop = location[1];
        getViewTreeObserver().addOnPreDrawListener(positionListener);
    }

    public void unlockLibrarySearch() {
        if (lockedHeight == 0) return;
        lockedHeight = 0;
        lockedWidth = 0;
        ViewTreeObserver observer = getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnPreDrawListener(positionListener);
        setTranslationY(originalTranslation);
        requestLayout();
    }

    private boolean restoreTop() {
        if (lockedHeight > 0) {
            getLocationOnScreen(location);
            int currentTop = location[1];
            // Some keyboards make the OS reserve a strip at the top. Content outside
            // that frame is clipped by the window, even if its layout position is restored.
            getRootView().getLocationOnScreen(location);
            getWindowVisibleDisplayFrame(visibleFrame);
            int safeTop = Math.max(lockedTop, location[1]);
            if (!visibleFrame.isEmpty()) safeTop = Math.max(safeTop, visibleFrame.top);
            int correction = safeTop - currentTop;
            if (correction != 0) setTranslationY(getTranslationY() + correction);
        }
        return true;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (lockedHeight > 0) {
            if (MeasureSpec.getSize(widthSpec) == lockedWidth) {
                heightSpec = MeasureSpec.makeMeasureSpec(lockedHeight, MeasureSpec.EXACTLY);
            } else {
                // Rotation and real window resizes should use their own viewport.
                unlockLibrarySearch();
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    protected void onDetachedFromWindow() {
        unlockLibrarySearch();
        super.onDetachedFromWindow();
    }
}
