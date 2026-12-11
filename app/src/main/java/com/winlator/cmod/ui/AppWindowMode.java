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
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.preference.PreferenceManager;

import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Controls the Android system bars for the emulator interface. */
public final class AppWindowMode {
    public static final String FULLSCREEN = "app_fullscreen";

    private AppWindowMode() {}

    public static boolean isFullscreen(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(FULLSCREEN, true);
    }

    public static void applyEdgeToEdge(Window window) {
        WindowCompat.setDecorFitsSystemWindows(window, false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }
        apply(window.getContext(), window);
    }

    public static void apply(Context context, Window window) {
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
        controller.hide(WindowInsetsCompat.Type.statusBars());
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.navigationBars());
        } else {
            controller.show(WindowInsetsCompat.Type.navigationBars());
        }
    }

    public static void installContentInsets(View content) {
        installContentInsets(content, false);
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout) {
        installContentInsets(content, extendIntoLandscapeCutout, true);
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout, boolean handleIme) {
        installContentInsets(content, extendIntoLandscapeCutout, handleIme, insets -> false, inset -> {});
    }

    public static void installContentInsets(View content, boolean extendIntoLandscapeCutout, boolean handleIme,
                                             Predicate<WindowInsetsCompat> suppressImePadding,
                                             IntConsumer onStableTopInset) {
        ViewCompat.setOnApplyWindowInsetsListener(content, new OnApplyWindowInsetsListener() {
            private Insets lastImeInsets = Insets.NONE;

            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                // The shade can take focus without changing the app window or its keyboard.
                if (handleIme && view.hasWindowFocus()) lastImeInsets = insets.getInsets(WindowInsetsCompat.Type.ime());
                Insets navigation = isFullscreen(view.getContext()) ? Insets.NONE
                        : insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars());
                Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
                int statusTop = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top;
                onStableTopInset.accept(Math.max(statusTop, cutout.top));
                if (extendIntoLandscapeCutout
                        && view.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    cutout = Insets.of(0, cutout.top, 0, cutout.bottom);
                }
                Insets imePadding = handleIme && suppressImePadding.test(insets) ? Insets.NONE : lastImeInsets;
                Insets padding = Insets.max(imePadding, Insets.max(navigation, cutout));
                if (view.getPaddingLeft() != padding.left || view.getPaddingTop() != 0
                        || view.getPaddingRight() != padding.right || view.getPaddingBottom() != padding.bottom) {
                    view.setPadding(padding.left, 0, padding.right, padding.bottom);
                }

                int handled = WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.navigationBars()
                        | WindowInsetsCompat.Type.displayCutout();
                return new WindowInsetsCompat.Builder(insets)
                        .setDisplayCutout(null)
                        .setInsets(handleIme ? handled | WindowInsetsCompat.Type.ime() : handled, Insets.NONE)
                        .setInsetsIgnoringVisibility(handled, Insets.NONE)
                        .build();
            }
        });
        ViewCompat.requestApplyInsets(content);
    }
}
