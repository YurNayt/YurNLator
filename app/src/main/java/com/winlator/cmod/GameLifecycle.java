package com.winlator.cmod;

import android.app.PictureInPictureParams;
import android.graphics.Rect;
import android.os.Build;
import android.util.Rational;
import android.view.View;

import androidx.core.view.GravityCompat;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.session.WineSessionService;
import com.winlator.cmod.session.WineSessionLease;
import com.winlator.cmod.session.WineShutdown;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;

import java.util.concurrent.CompletableFuture;

/**
 * YurNLator base, part 14: the game screen's life: pause and resume (Wine's processes stop while
 * the screen is away, not in picture-in-picture), picture-in-picture, the back button (the menu),
 * pointer capture with the window's focus, exit and the final clean-up. Moved out of the game screen.
 */
final class GameLifecycle {
    private final XServerDisplayActivity a;

    GameLifecycle(XServerDisplayActivity activity) { this.a = activity; }

    void resume() {
        WineSessionService.stop(a);
        if (a.perf != null) a.perf.setGameplayVisible(true);
        if (a.environment != null) {
            a.xServerView.onResume();
            if (GuestProgramLauncherComponent.getPid() > 0) a.environment.onResume();
        }
        if (a.playtime != null) a.playtime.resume();
        if (a.gyroInput != null) a.gyroInput.apply();
        if (a.environment != null && GuestProgramLauncherComponent.getPid() > 0 && !a.isInPictureInPictureMode())
            WineShutdown.setPaused(a.imageFs.getRootDir(), false);
    }

    /** Before the system pause: what must stop while the screen is still ours. */
    void beforePause() {
        // Protect the guest while switching apps or entering PiP, before losing foreground access.
        if (!exiting && !a.isFinishing() && a.wineInfo != null) WineSessionService.start(a);
        if (a.taskManagerSidebar != null) a.taskManagerSidebar.stop();
        if (a.gyroInput != null) a.gyroInput.stop();
        a.quickMenuBridge.stopTasks();
    }

    /** After the system pause: Wine sleeps unless the game stays visible in picture-in-picture. */
    void afterPause() {
        if (a.perf != null) a.perf.setGameplayVisible(a.isInPictureInPictureMode());
        if (!exiting && !a.isFinishing() && !a.isInPictureInPictureMode()) {
            if (a.environment != null) {
                if (GuestProgramLauncherComponent.getPid() > 0) a.environment.onPause();
                a.xServerView.onPause();
            }
            if (a.environment != null && GuestProgramLauncherComponent.getPid() > 0) WineShutdown.setPaused(a.imageFs.getRootDir(), true);
        }
        if (a.playtime != null) a.playtime.pause();
    }

    void enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        int w = a.xServer.screenInfo.width;
        int h = a.xServer.screenInfo.height;
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(w, h));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && a.xServerView != null) {
            int[] loc = new int[2];
            a.xServerView.getLocationOnScreen(loc);
            builder.setSourceRectHint(new Rect(loc[0], loc[1],
                    loc[0] + a.xServerView.getWidth(), loc[1] + a.xServerView.getHeight()));
        }
        a.enterPictureInPictureMode(builder.build());
    }

    void pipChanged(boolean inPip) {
        if (a.xServerView == null) return;
        a.xServerView.setPipMode(inPip);
        if (inPip) return;
        a.xServerView.post(() -> {
            if (a.xServerView == null) return;
            int w = a.xServerView.getWidth();
            int h = a.xServerView.getHeight();
            if (w > 0 && h > 0) a.xServerView.onSurfaceChanged(w, h);
        });
        // With the touch controls on, the SurfaceView's surface sometimes stays where the PiP window
        // animation left it: the picture shows shifted right and cut, the HUD and the controls
        // (normal views) are fine. Hiding and showing the view makes Android place the surface again
        // (the renderer re-attaches it as after a pause).
        a.xServerView.postDelayed(() -> {
            if (a.xServerView == null || a.isInPictureInPictureMode()) return;
            a.xServerView.setVisibility(View.INVISIBLE);
            a.xServerView.post(() -> {
                if (a.xServerView == null) return;
                a.xServerView.setVisibility(View.VISIBLE);
                a.xServerView.requestLayout();
            });
        }, 400);
    }

    /** Back opens / closes the menu while a game runs. */
    void back() {
        if (a.environment == null) return;
        if (!a.drawerLayout.isDrawerOpen(GravityCompat.START)) a.drawerLayout.openDrawer(GravityCompat.START);
        else a.drawerLayout.closeDrawers();
    }

    /** "Capture external pointer": the mouse is captured while the game has the focus. */
    void focusChanged(boolean hasFocus) {
        if (a.touchpadView == null) return;
        if (hasFocus && a.cursorLock) a.touchpadView.requestPointerCapture();
        else if (!hasFocus) a.touchpadView.releasePointerCapture();
    }

    /** Leaves the game: servers stopped, Wine ended, then the screen closes. */
    private volatile boolean exiting;
    private final CompletableFuture<Void> stopped = new CompletableFuture<>();

    void exit() {
        // Exit and the game ending by itself can both arrive: the session stops once.
        if (exiting) return;
        exiting = true;
        com.winlator.cmod.core.RendererDriverGuard.disarm(a);
        boolean removeLoadingBar = PreferenceManager.getDefaultSharedPreferences(a)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        if (!removeLoadingBar) a.preloaderDialog.showOnUiThread(R.string.shutdown);

        if (a.xServerView != null) {
            a.xServerView.forceCleanup();
            a.xServerView.setVisibility(View.GONE);
        }
        if (a.playtime != null) a.playtime.pause();

        // Stopping the servers waits for their threads: off the UI thread. A game hung inside an
        // X request kept the X server's thread busy and the wait froze the whole app (ANR on Exit).
        Thread stopper = new Thread(() -> {
            try {
                stopGuest();
                if (a.shaderSession != null) a.shaderSession.finish();
                if (a.container != null)
                    com.winlator.cmod.components.ComponentExecInstaller.finish(a, a.container, a.getIntent());
                // Wine is stopped, its files are written: copy the saves to Download/YurNLator/Saves.
                if (a.container != null)
                    com.winlator.cmod.core.SaveBackup.backupAsync(a.container, com.winlator.cmod.core.SaveBackup.Reason.SESSION);
                // A game from the Steam library: changed saves up to Steam Cloud, earned achievements to the profile.
                try { com.winlator.cmod.store.epic.EpicSync.afterExitAsync(a, a.container, a.shortcut); }
                catch (Throwable t) { android.util.Log.w("EpicSync", "after exit", t); }
                com.winlator.cmod.store.steam.AchievementWatcher.stop();
                com.winlator.cmod.store.epic.EpicAchievements.stop();
                try { com.winlator.cmod.store.steam.SteamPlaying.stop(); }
                catch (Throwable t) { android.util.Log.w("SteamPlaying", "stop", t); }
                try { com.winlator.cmod.store.steam.SteamSync.afterExitAsync(a, a.container, a.shortcut); }
                catch (Throwable t) { android.util.Log.w("SteamSync", "after exit", t); }
            } finally {
                stopped.complete(null);
                a.runOnUiThread(() -> {
                    if (a.isDestroyed()) return;
                    a.preloaderDialog.closeOnUiThread();
                    a.finish();
                });
            }
        }, "GameExit");
        stopper.setDaemon(true);
        stopper.start();
    }

    // onDestroy can follow a swipe without exit(), or race an already running exit.
    // Called after preparation unwinds. Keep the shared image locked through the last sweep.
    void releaseWhenStopped(WineSessionLease lease) {
        if (exiting) {
            stopped.thenRun(lease::close);
        } else if (a.environment == null) {
            lease.close();
        } else {
            exiting = true;
            new Thread(() -> {
                try { stopGuest(); }
                finally { lease.close(); }
            }, "WineTaskRemoved").start();
        }
    }

    private void stopGuest() {
        // Let Wine flush the prefix while its display and audio servers are still available.
        // Stopping the launcher first would unconditionally SIGKILL the main process.
        sweep();
        try {
            if (a.midiHandler != null) a.midiHandler.stop();
            if (a.environment != null) a.environment.stopEnvironmentComponents();
            if (a.winHandler != null) a.winHandler.stop();
            if (a.wineRequestHandler != null) a.wineRequestHandler.stop();
        } catch (Throwable e) {
            android.util.Log.w("GameLifecycle", "stopping the session", e);
        }
        sweep();
        if (a.environment != null) {
            GuestProgramLauncherComponent launcher = a.environment.getComponent(GuestProgramLauncherComponent.class);
            if (launcher != null) launcher.restoreCross86AfterShutdown();
        }
    }

    private void sweep() {
        try {
            if (!WineShutdown.sweep(a.imageFs.getRootDir(), 1500))
                android.util.Log.w("GameLifecycle", "Wine processes still present after shutdown");
        } catch (WineShutdown.ScanUnavailable unavailable) {
            android.util.Log.w("GameLifecycle", "Wine shutdown could not be verified", unavailable);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** The screen is destroyed: sensors, performance changes, Wayland and the task manager stop. */
    void destroy() {
        com.winlator.cmod.widget.banner.HudSession.gameResolution = null;
        com.winlator.cmod.core.RendererDriverGuard.disarm(a);
        com.winlator.cmod.core.HudSensorFeed.INSTANCE.stop();
        if (a.perf != null) a.perf.stop();
        if (a.waylandSession != null) { a.waylandSession.stop(); a.waylandSession = null; }
        if (a.taskManagerSidebar != null) a.taskManagerSidebar.stop();
    }
}
