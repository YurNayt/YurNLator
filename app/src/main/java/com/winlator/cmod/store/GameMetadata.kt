package com.winlator.cmod.store

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.ExeVersionInfo
import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.store.epic.EpicInstaller
import com.winlator.cmod.store.epic.EpicLibrary
import com.winlator.cmod.store.steam.SteamInstaller
import com.winlator.cmod.store.steam.SteamLibrary
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Uses the store's title and installation directory, including for older shortcuts. */
object GameMetadata {
    private data class Install(val id: String, val title: String?, val dir: String?)
    private data class Title(val modified: Long, val length: Long, val value: String?)
    private val exeTitles = ConcurrentHashMap<File, Title>()

    @JvmStatic
    fun displayName(context: Context, shortcut: Shortcut): String = resolveDisplayName(context, shortcut, false).first

    private fun resolveDisplayName(context: Context, shortcut: Shortcut, includeExecutable: Boolean): Pair<String, File?> {
        val name = shortcut.name
        val written = shortcut.desktopName
        val exe = if (includeExecutable) GameFiles.executable(shortcut) else null
        // An explicit rename is authoritative. Store and executable metadata must not
        // replace a title the user deliberately chose.
        if (shortcut.getExtra("userRenamed") == "true") return (written.ifBlank { name }) to exe
        if (written.isNotBlank() && !StoreShortcuts.hasGeneratedName(name, written)) return name to exe

        val resolvedExe = if (includeExecutable) exe else GameFiles.executable(shortcut)
        val install = findInstall(context, shortcut, resolvedExe)
        install?.title?.let { return it to resolvedExe }
        val fallback = written.ifBlank { name }
        val label = fallback.replace(Regex("""\.(exe|bat|cmd)$""", RegexOption.IGNORE_CASE), "")
        if (resolvedExe != null && (identity(label) == identity(resolvedExe.nameWithoutExtension) || fallback == install?.id)) {
            return localTitle(shortcut.container, resolvedExe) to resolvedExe
        }
        return fallback to resolvedExe
    }

    /**
     * Resolves presentation-only titles for a complete shortcut collection. The returned
     * values are keyed by recordId; no disambiguated title is written back to a shortcut.
     */
    @JvmStatic
    fun displayNames(context: Context, shortcuts: List<Shortcut>): Map<String, String> {
        if (shortcuts.isEmpty()) return emptyMap()
        val recordIds = shortcuts.map(Shortcut::getRecordId)
        require(recordIds.all(String::isNotBlank)) {
            "Cannot resolve shortcut display names without migrated recordId values"
        }
        require(recordIds.size == recordIds.toSet().size) {
            "Cannot resolve shortcut display names when recordId values are duplicated"
        }

        data class Candidate(
            val shortcut: Shortcut,
            val base: String,
            val exe: File?,
            var qualifierLevel: Int = 0,
            var display: String = base
        )

        val candidates = shortcuts.map { shortcut ->
            val (resolvedName, exe) = resolveDisplayName(context, shortcut, true)
            val base = resolvedName.ifBlank { shortcut.name }
            Candidate(shortcut, base, exe)
        }

        // Advance only records that currently collide. This leaves every unique base title
        // untouched and makes the result independent of list order.
        repeat(candidates.size + 1) {
            val collisions = candidates.groupBy { displayIdentity(it.display) }
                .filterKeys { it.isNotEmpty() }
                .values.filter { it.size > 1 }
            if (collisions.isEmpty()) return candidates.associate { it.shortcut.getRecordId() to it.display }

            for (group in collisions) {
                for (candidate in group) {
                    candidate.qualifierLevel++
                    val qualifier = when (candidate.qualifierLevel) {
                        1 -> candidate.exe?.name?.takeIf(String::isNotBlank) ?: "EXE"
                        2 -> candidate.exe?.parentFile?.name?.takeIf(String::isNotBlank)
                            ?: candidate.shortcut.container?.name?.takeIf(String::isNotBlank) ?: "папка"
                        3 -> pathQualifier(candidate.exe)
                            ?: candidate.shortcut.container?.name?.takeIf(String::isNotBlank) ?: "путь"
                        4 -> candidate.shortcut.container?.name?.takeIf(String::isNotBlank) ?: "контейнер"
                        else -> {
                            val recordId = candidate.shortcut.getRecordId()
                            val otherIds = group.asSequence()
                                .filter { it !== candidate }
                                .map { it.shortcut.getRecordId() }
                                .toList()
                            val prefixLength = (6..recordId.length).firstOrNull { length ->
                                otherIds.none { it.startsWith(recordId.take(length), ignoreCase = true) }
                            } ?: recordId.length
                            "ID-${recordId.take(prefixLength).ifBlank { "unknown" }}"
                        }
                    }
                    candidate.display = "${candidate.base} ($qualifier)"
                }
            }
        }

        // recordId is expected to be unique after migration; retain it in the final label
        // even in the unlikely event that pathological input still collided above.
        return candidates.associate { candidate ->
            candidate.shortcut.getRecordId() to
                if (candidate.qualifierLevel > 4) candidate.display else "${candidate.display} (${candidate.shortcut.getRecordId()})"
        }
    }

    @JvmStatic
    fun titleForFile(context: Context, container: Container, exe: File): String =
        findInstall(context, null, exe)?.title ?: localTitle(container, exe)

    fun directory(context: Context, shortcut: Shortcut): File? {
        val exe = GameFiles.executable(shortcut)
        val recorded = shortcut.getExtra("gameDir").takeIf { it.isNotBlank() }?.let(::File)
        val store = findInstall(context, shortcut, exe)?.dir?.let(::File)
        return sequenceOf(store, recorded).filterNotNull().firstOrNull { it.isAbsolute && it.isDirectory }
            ?.let(GameFiles::canonical) ?: exe?.let { GameFiles.folder(shortcut.container, it) }
    }

    private fun localTitle(container: Container, exe: File): String {
        val modified = exe.lastModified()
        val length = exe.length()
        val info = exeTitles[exe]?.takeIf { it.modified == modified && it.length == length }
            ?: Title(modified, length, ExeVersionInfo.gameName(exe)).also { exeTitles[exe] = it }
        val fallback = exe.nameWithoutExtension.replace('_', ' ').trim().ifBlank { exe.name }
        return info.value?.takeUnless { it.equals(exe.nameWithoutExtension, true) }
            ?: GameFiles.folder(container, exe)?.name?.replace('_', ' ')?.trim()?.takeIf(String::isNotEmpty)
            ?: info.value ?: fallback
    }

    internal fun storeTitle(title: String?, id: String): String? =
        title?.trim()?.takeIf { it.isNotEmpty() && !it.equals(id, true) }

    private fun findInstall(context: Context, shortcut: Shortcut?, exe: File?): Install? {
        val steamId = shortcut?.getExtra("steamAppId")?.toIntOrNull()
        val epicId = shortcut?.getExtra("epicApp")?.takeIf { it.isNotBlank() }
        val path = exe?.let(GameFiles::canonical)?.toPath()
        fun contains(dir: String) = path != null && dir.isNotBlank() && path.startsWith(GameFiles.canonical(File(dir)).toPath())

        if (epicId == null && (steamId != null || path != null)) {
            SteamInstaller.load(context)
            val installed = if (steamId != null) SteamInstaller.installed.value[steamId]
            else SteamInstaller.installed.value.values.firstOrNull { contains(it.dir) }
            val id = steamId ?: installed?.appId
            if (id != null) {
                val title = storeTitle(installed?.name, id.toString()) ?: run {
                    SteamLibrary.loadCached(context)
                    storeTitle(SteamLibrary.get(id)?.name, id.toString())
                }
                return Install(id.toString(), title, installed?.dir)
            }
        }
        if (epicId != null || path != null) {
            EpicInstaller.load(context)
            val installed = if (epicId != null) EpicInstaller.installed.value[epicId]
            else EpicInstaller.installed.value.values.firstOrNull { contains(it.dir) }
            val id = epicId ?: installed?.appName
            if (id != null) {
                val title = storeTitle(installed?.title, id) ?: run {
                    EpicLibrary.loadCached(context)
                    storeTitle(EpicLibrary.games.value?.firstOrNull { it.appName == id }?.title, id)
                }
                return Install(id, title, installed?.dir)
            }
        }
        return null
    }

    private fun identity(value: String) = value.filter(Char::isLetterOrDigit).lowercase(Locale.ROOT)

    private fun displayIdentity(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private fun pathQualifier(exe: File?): String? {
        exe ?: return null
        val path = runCatching { exe.canonicalPath }.getOrDefault(exe.absolutePath)
            .replace('\\', '/')
            .trim('/')
        val parts = path.split('/').filter(String::isNotBlank)
        return parts.takeLast(3).joinToString("/").takeIf(String::isNotBlank)
    }
}
