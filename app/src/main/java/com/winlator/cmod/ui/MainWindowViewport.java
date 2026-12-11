package com.winlator.cmod.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import com.winlator.cmod.R;

import java.util.function.IntConsumer;

/** Holds the library's viewport in place when the system moves or resizes it for the keyboard. */
public final class MainWindowViewport extends FrameLayout {
    private final int[] location = new int[2];
    private final Rect visibleFrame = new Rect();
    private final ViewTreeObserver.OnPreDrawListener positionListener = this::restoreTop;
    private int lockedWidth;
    private int lockedHeight;
    private int lockedTop;
    private float originalTranslation;
    private View searchToolbar;
    private float toolbarTranslation;
    private float toolbarZ;
    private int searchHeaderInset;
    private IntConsumer searchHeaderInsetListener;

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
        searchToolbar = findViewById(R.id.Toolbar);
        if (searchToolbar != null) {
            toolbarTranslation = searchToolbar.getTranslationY();
            toolbarZ = searchToolbar.getTranslationZ();
        }
        getViewTreeObserver().addOnPreDrawListener(positionListener);
    }

    public void unlockLibrarySearch() {
        if (lockedHeight == 0) return;
        lockedHeight = 0;
        lockedWidth = 0;
        ViewTreeObserver observer = getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnPreDrawListener(positionListener);
        setTranslationY(originalTranslation);
        restoreToolbarPosition();
        searchToolbar = null;
        updateSearchHeaderInset(0);
        requestLayout();
    }

    public void setSearchHeaderInsetListener(IntConsumer listener) {
        searchHeaderInsetListener = listener;
        if (listener != null) listener.accept(searchHeaderInset);
    }

    private void updateSearchHeaderInset(int inset) {
        if (searchHeaderInset == inset) return;
        searchHeaderInset = inset;
        if (searchHeaderInsetListener != null) searchHeaderInsetListener.accept(inset);
    }

    private void restoreToolbarPosition() {
        if (searchToolbar == null) return;
        searchToolbar.setTranslationY(toolbarTranslation);
        searchToolbar.setTranslationZ(toolbarZ);
    }

    private boolean restoreTop() {
        if (lockedHeight > 0) {
            getLocationOnScreen(location);
            int correction = lockedTop - location[1];
            if (correction != 0) setTranslationY(getTranslationY() + correction);

            // Keep the game list anchored. Only move the input when Android covers the top edge.
            getRootView().getLocationOnScreen(location);
            getWindowVisibleDisplayFrame(visibleFrame);
            int safeTop = Math.max(lockedTop, location[1]);
            if (!visibleFrame.isEmpty()) safeTop = Math.max(safeTop, visibleFrame.top);
            if (searchToolbar != null && searchToolbar.getVisibility() == View.VISIBLE) {
                searchToolbar.getLocationOnScreen(location);
                int normalToolbarTop = location[1] - Math.round(searchToolbar.getTranslationY() - toolbarTranslation);
                int toolbarInset = Math.max(0, safeTop - normalToolbarTop);
                searchToolbar.setTranslationY(toolbarTranslation + toolbarInset);
                searchToolbar.setTranslationZ(toolbarInset > 0 ? toolbarZ + 1f : toolbarZ);
                updateSearchHeaderInset(0);
            } else {
                restoreToolbarPosition();
                updateSearchHeaderInset(safeTop - lockedTop);
            }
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
