package com.winlator.cmod.ui.library

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.DriverNames
import com.winlator.cmod.session.FrameGenSession
import com.winlator.cmod.session.WaylandSupport
import com.winlator.cmod.ui.settings.readConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun environmentDetails(
    context: Context, contents: ContentsManager, item: LibraryItem, shortcut: Shortcut
): LibraryItem = runCatching {
    val container = shortcut.container
    val info = WineInfo.fromIdentifier(context, contents, shortcut.wineVersion)
    val version = info.fullVersion().removeSuffix(".0")
    val runtime = (if (info.type.equals("proton", true)) "Proton " else "Wine ") + version + " " + info.getArch()
    val backend = shortcut.getExtra("displayBackend").ifBlank { container.getExtra("displayBackend", "x11") }
    val renderer = when {
        backend == "wayland" && WaylandSupport.isLayerCapable(info.path) -> "Wayland"
        shortcut.getUseDisplayX() -> "DisplayX"
        shortcut.getRendererNative() -> "EGL"
        else -> "Vulkan"
    }
    val emulator = Cross86Runtime.launchEmulator(shortcut.getExtra("emulator", container.emulator),
        shortcut.wineVersion, info)
    val translator = when {
        !info.isArm64EC() -> "Box64"
        Cross86Runtime.selected(emulator) -> "Cross86"
        emulator.equals("FEXCore", true) -> "FEXCore"
        else -> "WOWBox64"
    }
    val resolution = shortcut.getExtra("screenSize", container.screenSize)
    val driver = readConfig(shortcut.getExtra("graphicsDriverConfig", container.graphicsDriverConfig), "version", ';')
    val wrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper())
    val config = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig())
    val frameGen = FrameGenSession(shortcut, container)
    val graphics = buildList {
        add(renderer)
        if (wrapper.contains("dxvk", true)) {
            val dxvk = readConfig(config, "version", ',').ifBlank { DefaultVersion.DXVK }
            if (!dxvk.equals("none", true)) add("DXVK $dxvk")
            val vk = readConfig(config, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D }
            if (wrapper.contains("vkd3d", true) && !vk.equals("none", true)) add("VKD3D $vk")
        } else if (wrapper.isNotBlank()) add(if (wrapper.equals("wined3d", true)) "WineD3D" else wrapper)
        if (driver.isNotBlank()) add(DriverNames.selection(driver))
        if (frameGen.on()) add("FG ×${frameGen.multiplier()}")
    }
    item.copy(
        containerName = "$runtime · $renderer",
        listDetails = listOf(
            listOf(container.name, resolution).filter { it.isNotBlank() }.joinToString(" · "),
            "$runtime · $translator",
            graphics.joinToString(" · ")
        )
    )
}.getOrDefault(item)

internal fun resolveLibraryEnvironmentLabels(context: Context, items: List<LibraryItem>): List<LibraryItem> = runCatching {
    val manager = ContainerManager(context)
    val shortcuts = manager.loadShortcuts().filterNotNull().associateBy { it.file.path }
    val contents = ContentsManager(context).apply { syncContents() }
    items.map { item ->
        shortcuts[item.shortcutPath]?.let { environmentDetails(context, contents, item, it) } ?: item
    }
}.getOrDefault(items)

internal fun resolveLibraryEnvironmentLabel(context: Context, item: LibraryItem): String =
    resolveLibraryEnvironmentLabels(context, listOf(item)).firstOrNull()?.containerName ?: item.containerName

@Composable
internal fun libraryEnvironmentLabel(item: LibraryItem): String {
    val context = LocalContext.current
    val label by key(item.id) {
        produceState(item.containerName, item.shortcutPath, item.containerName) {
            value = withContext(Dispatchers.IO) { resolveLibraryEnvironmentLabel(context, item) }
        }
    }
    return label
}
