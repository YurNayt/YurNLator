package com.winlator.cmod.contents

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object FristOneRrPair {
    const val DRIVER_SOURCE = "builtin:panvk-frist"
    private const val DRIVER_URL = "https://github.com/FristOneRR/FristOneRR-Panvk-Driver/releases/download/v4.0.1/PanVK-FristOneRR-v4.0.1.zip"
    const val DRIVER_DOWNLOAD_KEY = "driver:$DRIVER_URL"
    private const val DRIVER_SHA256 = "d047e424f2a12662e35e74d8c6c680756b6dafe163107ab9485e303be743f4a5"
    private const val DRIVER_SIZE = 8652867L

    private val lock = Mutex()
    private val driverVersion = Regex("""FristOneRR[-_ (]*v?\.?(\d+)\.(\d+)(?:\.(\d+))?""", RegexOption.IGNORE_CASE)
    private val release = Regex("""/releases/download/v(\d+)\.(\d+)(?:\.(\d+))?/""")

    fun isCompatible(vararg labels: String?): Boolean = labels.any { label ->
        if (label == null) return@any false
        val match = driverVersion.find(label) ?: release.find(label)?.takeIf {
            label.startsWith("https://github.com/FristOneRR/FristOneRR-Panvk-Driver/", ignoreCase = true)
        } ?: return@any false
        val major = match.groupValues[1].toIntOrNull() ?: return@any false
        val minor = match.groupValues[2].toIntOrNull() ?: return@any false
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        // 4.0.0 had a Mali-G57 regression. The author fixed it in 4.0.1.
        (major == 3 && minor >= 6) || (major == 4 && (minor > 0 || patch > 0))
    }

    data class Installed(val driver: String, val wrapper: String)

    suspend fun installMissing(context: Context, selectedDriver: String): Installed? = lock.withLock {
        val drivers = AdrenotoolsManager(context)
        val installed = drivers.enumarateInstalledDrivers()
        fun compatible(id: String): Boolean = isCompatible(
            id,
            DriverOrigins.urlFor(context, id),
            drivers.getDriverName(id) + " " + drivers.getDriverVersion(id),
        )
        val driver = selectedDriver.takeIf { it in installed && compatible(it) }
            ?: DriverOrigins.installedIdFor(context, DRIVER_URL, installed)
            ?: installed.firstOrNull(::compatible)
            ?: RemoteDriverCatalog.install(context, DRIVER_URL, DRIVER_DOWNLOAD_KEY,
                "FristOneRR PanVK 4.0.1", DRIVER_SIZE, DRIVER_SHA256).takeIf { it.isNotBlank() }
            ?: return@withLock null
        val wrapper = WrapperManager.fristOneRrEntry()
        if (!WrapperManager.isInstalled(context, wrapper.id) &&
            WrapperManager.download(context, wrapper) != null) return@withLock null
        Installed(driver, wrapper.id)
    }
}
