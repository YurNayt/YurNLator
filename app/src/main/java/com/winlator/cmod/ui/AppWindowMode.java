package com.winlator.cmod.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.preference.PreferenceManager;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Controls the Android system bars for the emulator interface. */
public final class AppWindowMode {
    public static final String FULLSCREEN = "app_fullscreen";
    private static final Set<View> pendingStatusBarHides = Collections.newSetFromMap(new WeakHashMap<>());

    private static final Set<View> insetRoots = Collections.newSetFromMap(new WeakHashMap<>());

    public static boolean isInsetRoot(View view) {
        return insetRoots.contains(view);
    }

    private AppWindowMode() {}

    public static boolean isFullscreen(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(FULLSCREEN, true);
    }

    public static void applyEdgeToEdge(Window window) {
        applyEdgeToEdge(window, false);
    }

    public static void applyEdgeToEdge(Window window, boolean deferStatusBarHide) {
        WindowCompat.setDecorFitsSystemWindows(window, false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }
        apply(window.getContext(), window, deferStatusBarHide);
    }

    public static void apply(Context context, Window window) {
        apply(context, window, false);
    }

    private static void apply(Context context, Window window, boolean deferStatusBarHide) {
        boolean fullscreen = isFullscreen(context);
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(!fullscreen);
        }

        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (fullscreen) {
            if (deferStatusBarHide) reapplyStatusBarHiding(window);
            else hideStatusBar(window);
            controller.hide(WindowInsetsCompat.Type.navigationBars());
        } else {
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_DEFAULT);
            controller.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    private static void hideStatusBar(Window window) {
        if (!isFullscreen(window.getContext())) return;
        WindowCompat.getInsetsController(window, window.getDecorView()).hide(WindowInsetsCompat.Type.statusBars());
    }

    public static void reapplyStatusBarHiding(Window window) {
        if (!isFullscreen(window.getContext())) return;
        View decor = window.getDecorView();
        // Search, focus and IME callbacks can all request the same change in one frame.
        if (!decor.isAttachedToWindow() || !pendingStatusBarHides.add(decor)) return;
        decor.postOnAnimation(() -> {
            pendingStatusBarHides.remove(decor);
            if (decor.isAttachedToWindow() && decor.hasWindowFocus()) hideStatusBar(window);
        });
    }

    public static void installStatusBarRestoreAfterImeAnimation(Window window, View content, BooleanSupplier shouldRestore) {
        ViewCompat.setWindowInsetsAnimationCallback(content,
                new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    @Override
                    public WindowInsetsCompat onProgress(WindowInsetsCompat insets,
                                                         List<WindowInsetsAnimationCompat> runningAnimations) {
                        return insets;
                    }

                    @Override
                    public void onEnd(WindowInsetsAnimationCompat animation) {
                        int ime = WindowInsetsCompat.Type.ime();
                        if ((animation.getTypeMask() & ime) == 0 || !shouldRestore.getAsBoolean()) return;
                        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(window.getDecorView());
                        if (insets != null && !insets.isVisible(ime)) reapplyStatusBarHiding(window);
                    }
                });
    }

    public static void installContentInsets(View content) {
        installContentInsets(content, false);
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout) {
        installContentInsets(content, extendIntoLandscapeCutout, true);
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout, boolean handleIme) {
        installContentInsets(content, extendIntoLandscapeCutout, handleIme, insets -> false, bottom -> {});
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout, boolean handleIme,
                                             Predicate<WindowInsetsCompat> passImeToContent,
                                             IntConsumer onAppliedSystemBottom) {
        insetRoots.add(content);
        ViewCompat.setOnApplyWindowInsetsListener(content, new OnApplyWindowInsetsListener() {
            private Insets lastImeInsets = Insets.NONE;

            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                // The shade can take focus without changing the app window or its keyboard.
                if (handleIme && view.hasWindowFocus()) lastImeInsets = insets.getInsets(WindowInsetsCompat.Type.ime());
                boolean fullscreen = isFullscreen(view.getContext());
                Insets bars = fullscreen ? Insets.NONE
                        : insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars());
                Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
                if (fullscreen && extendIntoLandscapeCutout
                        && view.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    cutout = Insets.of(0, cutout.top, 0, cutout.bottom);
                }
                boolean handleImeHere = handleIme && !passImeToContent.test(insets);
                Insets systemPadding = Insets.max(bars, cutout);
                Insets padding = handleImeHere ? Insets.max(lastImeInsets, systemPadding) : systemPadding;
                int top = fullscreen ? 0 : padding.top;
                if (view.getPaddingLeft() != padding.left || view.getPaddingTop() != top
                        || view.getPaddingRight() != padding.right || view.getPaddingBottom() != padding.bottom) {
                    view.setPadding(padding.left, top, padding.right, padding.bottom);
                }
                onAppliedSystemBottom.accept(systemPadding.bottom);

                int handled = WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.navigationBars()
                        | WindowInsetsCompat.Type.displayCutout();
                return new WindowInsetsCompat.Builder(insets)
                        .setDisplayCutout(null)
                        .setInsets(handleImeHere ? handled | WindowInsetsCompat.Type.ime() : handled, Insets.NONE)
                        .setInsetsIgnoringVisibility(handled, Insets.NONE)
                        .build();
            }
        });
        ViewCompat.requestApplyInsets(content);
    }
}
