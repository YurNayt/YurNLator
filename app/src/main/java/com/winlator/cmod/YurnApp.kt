package com.winlator.cmod

import android.app.Application
import com.winlator.cmod.core.CrashReports

/** Installs the crash reporter in every process of the app (main screens and the game screen). */
class YurnApp : Application() {
    val containerCopyCoordinator: com.winlator.cmod.container.ContainerCopyCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.winlator.cmod.container.ContainerCopyCoordinator(this)
    }

    override fun onCreate() {
        super.onCreate()
        CrashReports.install(this)
        com.winlator.cmod.ui.UiStrings.install(this)
        // Singletons that hold Compose state are created here, outside any composition. Created
        // lazily by their first reader inside a composition, their state belonged to that
        // composition's snapshot, and a later frame crashed with "Reading a state that was
        // created after the snapshot was taken" (seen with the update download's progress).
        for (init in listOf<() -> Any>(
            { com.winlator.cmod.core.DownloadTracker.states },
            { com.winlator.cmod.core.LocalInstalls.revision },
            { com.winlator.cmod.contents.WrapperManager.revision },
            { com.winlator.cmod.contents.ContentFileImport.revision },
            { com.winlator.cmod.ui.LandscapeNavRail },
            { com.winlator.cmod.ui.theme.WinlatorThemeManager },
            { com.winlator.cmod.ui.quickmenu.QuickMenuHost },
        )) runCatching { init() }
        // A driver that crashed the app while being probed is not loaded here again.
        runCatching { com.winlator.cmod.core.GPUInformation.recoverFromProbeCrash(this) }
        // Performance controls (from Bannerlator): restore anything a killed session left changed,
        // probe root, load the global defaults.
        runCatching {
            com.winlator.cmod.perf.RootManager.onAppStartup(this)
            com.winlator.cmod.perf.TempWatchdog.init(this)
            com.winlator.cmod.perf.PerformanceSettings.init(this)
            com.winlator.cmod.perf.galaxy.GalaxyPerfManager.initialize(this)
        }
    }
}
