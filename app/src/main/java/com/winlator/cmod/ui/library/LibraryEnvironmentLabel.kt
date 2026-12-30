package com.winlator.cmod.ui.library

import android.content.Context
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.WineInfo

private fun environmentDetails(
    context: Context, contents: ContentsManager, item: LibraryItem, shortcut: Shortcut
): LibraryItem = runCatching {
    val info = WineInfo.fromIdentifier(context, contents, shortcut.wineVersion)
    val version = info.fullVersion().removeSuffix(".0")
    val runtime = (if (info.type.equals("proton", true)) "Proton " else "Wine ") + version
    item.copy(containerName = "$runtime · ${item.containerName}")
}.getOrDefault(item)

internal fun resolveLibraryEnvironmentLabels(context: Context, items: List<LibraryItem>): List<LibraryItem> = runCatching {
    val manager = ContainerManager(context)
    val shortcuts = manager.loadShortcuts().filterNotNull().associateBy { it.file.path }
    val contents = ContentsManager(context).apply { syncContents() }
    items.map { item ->
        shortcuts[item.shortcutPath]?.let { environmentDetails(context, contents, item, it) } ?: item
    }
}.getOrDefault(items)
