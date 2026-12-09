package com.winlator.cmod.store

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.ExeVersionInfo
import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.core.GameTitleGuess
import com.winlator.cmod.store.epic.EpicInstaller
import com.winlator.cmod.store.epic.EpicLibrary
import com.winlator.cmod.store.steam.SteamInstaller
import com.winlator.cmod.store.steam.SteamLibrary
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/** Uses the store's title and installation directory, including for older shortcuts. */
object GameMetadata {
    private data class Install(val id: String, val title: String?, val dir: String?, val steam: Boolean = false)
    private data class Title(val modified: Long, val length: Long, val value: String?)
    private val exeTitles = ConcurrentHashMap<File, Title>()

    data class DisplayName @JvmOverloads constructor(val title: String, val suffix: String = "") {
        val text: String get() = title + suffix
        fun qualified(qualifier: String) = copy(suffix = "$suffix ($qualifier)")
    }

    @JvmStatic
    fun displayName(context: Context, shortcut: Shortcut): DisplayName = resolveDisplayName(context, shortcut, false).first

    private fun resolveDisplayName(context: Context, shortcut: Shortcut, includeExecutable: Boolean): Pair<DisplayName, File?> {
        val name = shortcut.name
        val written = shortcut.desktopName
        val exe = if (includeExecutable || shortcut.getExtra("userRenamed") != "true") GameFiles.executable(shortcut) else null
        // An explicit rename is authoritative for display. Artwork is resolved independently.
        if (shortcut.getExtra("userRenamed") == "true") return DisplayName(written.ifBlank { name }) to exe

        val fallback = written.ifBlank { name }
        val install = findInstall(context, shortcut, exe)
        val remembered = if (exe == null) rememberedDisplay(context, shortcut) else null
        if (remembered != null && install?.title == null) return remembered

        fun remember(title: DisplayName): Pair<DisplayName, File?> {
            val location = exe ?: remembered?.second
            ShortcutMetadata.write(context, shortcut, "display", JSONObject()
                .put("title", title.title).put("suffix", title.suffix).put("exe", location?.path))
            return title to location
        }

        if (isLauncher(fallback, exe)) {
            val game = install?.title ?: exe?.let { launcherGame(shortcut, it) }
            if (game != null) {
                val label = fallback.replace(executableExtension, "")
                val title = DisplayName(game)
                return remember(if (identity(label) == identity(game)) title else title.qualified(label))
            }
        }

        if (written.isNotBlank() && !StoreShortcuts.hasGeneratedName(name, written)) return DisplayName(name) to exe
        install?.title?.let { return remember(DisplayName(it)) }
        val label = fallback.replace(executableExtension, "")
        if (exe != null && (identity(label) == identity(exe.nameWithoutExtension) || fallback == install?.id)) {
            return remember(DisplayName(localTitle(shortcut.container, exe)))
        }
        return DisplayName(fallback) to exe
    }

    private fun rememberedDisplay(context: Context, shortcut: Shortcut): Pair<DisplayName, File?>? {
        val data = ShortcutMetadata.read(context, shortcut, "display") ?: return null
        val title = data.optString("title").takeIf(String::isNotBlank) ?: return null
        val exe = data.optString("exe").takeIf(String::isNotBlank)?.let(::File)
        return DisplayName(title, data.optString("suffix")) to exe
    }

    internal data class ArtworkLookup(
        val steamId: Int?, val verifiedTitle: String?, val queries: List<String>, val officialFallbackQueries: List<String>
    )

    internal fun artworkLookup(context: Context, shortcut: Shortcut): ArtworkLookup {
        val exe = GameFiles.executable(shortcut)
        val install = findInstall(context, shortcut, exe)
        val steamId = install?.takeIf { it.steam }?.id?.toIntOrNull()
        if (exe == null && install?.title == null && steamId == null) {
            ShortcutMetadata.read(context, shortcut, "artwork")?.let { data ->
                fun queries(key: String) = data.optJSONArray(key)?.let { array ->
                    List(array.length()) { array.optString(it) }.filter(String::isNotBlank)
                }.orEmpty()
                return ArtworkLookup(data.optInt("steamId").takeIf { it > 0 },
                    data.optString("title").takeIf(String::isNotBlank), queries("queries"), queries("official"))
            }
        }
        val label = shortcut.desktopName.ifBlank { shortcut.name }
        val localLabel = label.takeUnless { shortcut.getExtra("userRenamed") == "true" }
        val isLauncher = isLauncher(localLabel.orEmpty(), exe)
        val title = install?.title ?: when {
            exe == null -> rememberedDisplay(context, shortcut)?.first?.title
            isLauncher -> launcherGame(shortcut, exe)
            else -> exeTitle(exe)?.takeUnless {
                identity(it) == identity(exe.nameWithoutExtension) || isLauncher(it, null)
            }
        }
        val localQueries = if (isLauncher || install != null) emptyList() else {
            // A PE can report an internal project name or a shortened title. Look for an
            // exact catalog match from the other local sources, excluding a manual rename.
            GameTitleGuess.candidates(localLabel, exe)
        }
        val queries = if (title != null) listOf(title) else localQueries
        val official = localQueries.filterNot { it.equals(title, ignoreCase = true) }
        val lookup = ArtworkLookup(steamId, title, queries, official)
        if ((exe != null || install != null) && (steamId != null || queries.isNotEmpty())) {
            ShortcutMetadata.write(context, shortcut, "artwork", JSONObject()
                .put("steamId", steamId).put("title", title)
                .put("queries", JSONArray(queries)).put("official", JSONArray(official)))
        }
        return lookup
    }

    private val executableExtension = Regex("""\.(exe|bat|cmd)$""", RegexOption.IGNORE_CASE)
    private val launcherWord = Regex("""\b(launcher|launch|bootstrapper|лаунчер)\b""", RegexOption.IGNORE_CASE)
    private val camelCase = Regex("([a-z])([A-Z])")

    private fun isLauncher(label: String, exe: File?) =
        sequenceOf(label, exe?.nameWithoutExtension).filterNotNull().any {
            launcherWord.containsMatchIn(it.replace('_', ' ').replace(camelCase, "$1 $2"))
        }

    /** Corroborate a sibling's PE title with the launcher, its arguments or the game directory. */
    private fun launcherGame(shortcut: Shortcut, launcher: File): String? {
        val folder = GameFiles.folder(shortcut.container, launcher) ?: return null
        val siblings = launcher.parentFile?.listFiles { file ->
            file.isFile && file.extension.equals("exe", true) && file != launcher && !isLauncher("", file)
        } ?: return null
        if (siblings.size > 64) return null
        val launcherTitle = exeTitle(launcher)?.replace(launcherWord, "")?.let(::identity)
        val folderTitle = identity(folder.name)
        val directory = launcher.parentFile?.let(GameFiles::canonical) ?: return null
        val candidates = siblings.mapNotNull { game ->
            if (GameFiles.canonical(game).parentFile != directory) return@mapNotNull null
            val title = exeTitle(game) ?: return@mapNotNull null
            val key = identity(title)
            if (key.isEmpty() || isLauncher(title, null)) return@mapNotNull null
            game to title
        }
        fun referencedBy(text: CharSequence) = candidates.filter { (game, _) ->
            Regex("""(?i)(?<![\p{L}\p{N}_.-])${Regex.escape(game.name)}(?![\p{L}\p{N}_.-])""")
                .containsMatchIn(text)
        }.map { it.second }.distinctBy(::identity)
        val commandTargets = referencedBy(shortcut.path)
        if (commandTargets.isNotEmpty()) return commandTargets.singleOrNull()

        // Some small local launchers embed their sibling's executable name instead of
        // passing it as an argument. Require an unambiguous sibling with its own PE title.
        if (candidates.isNotEmpty() && launcher.length() in 1..4_194_304L) {
            val program = runCatching { launcher.readBytes().toString(Charsets.ISO_8859_1) }.getOrNull()
            if (program != null) {
                val targets = referencedBy(program)
                if (targets.isNotEmpty()) return targets.singleOrNull()
            }
        }
        return candidates.map { it.second }.filter {
            identity(it) == folderTitle || identity(it) == launcherTitle
        }.distinctBy(::identity).singleOrNull()
    }

    /**
     * Resolves presentation-only titles for a complete shortcut collection. The returned
     * values are keyed by recordId; no disambiguated title is written back to a shortcut.
     */
    @JvmStatic
    fun displayNames(context: Context, shortcuts: List<Shortcut>): Map<String, DisplayName> {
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
            val base: DisplayName,
            val exe: File?,
            var qualifierLevel: Int = 0,
            var display: DisplayName = base
        )

        val candidates = shortcuts.map { shortcut ->
            val (resolvedName, exe) = resolveDisplayName(context, shortcut, true)
            val base = resolvedName.takeIf { it.title.isNotBlank() } ?: DisplayName(shortcut.name)
            Candidate(shortcut, base, exe)
        }

        // Advance only records that currently collide. This leaves every unique base title
        // untouched and makes the result independent of list order.
        repeat(candidates.size + 1) {
            val collisions = candidates.groupBy { displayIdentity(it.display.text) }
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
                    candidate.display = candidate.base.qualified(qualifier)
                }
            }
        }

        // recordId is expected to be unique after migration; retain it in the final label
        // even in the unlikely event that pathological input still collided above.
        return candidates.associate { candidate ->
            candidate.shortcut.getRecordId() to
                if (candidate.qualifierLevel > 4) candidate.display else candidate.display.qualified(candidate.shortcut.getRecordId())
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

    private fun exeTitle(exe: File): String? {
        val modified = exe.lastModified()
        val length = exe.length()
        val info = exeTitles[exe]?.takeIf { it.modified == modified && it.length == length }
            ?: Title(modified, length, ExeVersionInfo.gameName(exe)).also { exeTitles[exe] = it }
        return info.value
    }

    private fun localTitle(container: Container, exe: File): String {
        val title = exeTitle(exe)
        val fallback = exe.nameWithoutExtension.replace('_', ' ').trim().ifBlank { exe.name }
        return title?.takeUnless { it.equals(exe.nameWithoutExtension, true) }
            ?: GameFiles.folder(container, exe)?.name?.replace('_', ' ')?.trim()?.takeIf(String::isNotEmpty)
            ?: title ?: fallback
    }

    internal fun storeTitle(title: String?, id: String): String? =
        title?.trim()?.takeIf { it.isNotEmpty() && !it.equals(id, true) }

    private fun findInstall(context: Context, shortcut: Shortcut?, exe: File?): Install? {
        val steamId = shortcut?.getExtra("steamAppId")?.toIntOrNull()
        val epicId = shortcut?.getExtra("epicApp")?.takeIf { it.isNotBlank() }
        val path = exe?.let(GameFiles::canonical)?.toPath()
        fun <T> matchingInstall(installs: Collection<T>, dir: (T) -> String): T? {
            if (path == null) return null
            val containing = installs.mapNotNull { install ->
                val location = dir(install).takeIf(String::isNotBlank)?.let { GameFiles.canonical(File(it)).toPath() }
                location?.takeIf { path.startsWith(it) }?.let { it.nameCount to install }
            }
            val depth = containing.maxOfOrNull { it.first } ?: return null
            return containing.singleOrNull { it.first == depth }?.second
        }

        if (epicId == null && (steamId != null || path != null)) {
            SteamInstaller.load(context)
            val installed = if (steamId != null) SteamInstaller.installed.value[steamId]
            else matchingInstall(SteamInstaller.installed.value.values) { it.dir }
            val id = steamId ?: installed?.appId
            if (id != null) {
                val title = storeTitle(installed?.name, id.toString()) ?: run {
                    SteamLibrary.loadCached(context)
                    storeTitle(SteamLibrary.get(id)?.name, id.toString())
                }
                return Install(id.toString(), title, installed?.dir, steam = true)
            }
        }
        if (epicId != null || path != null) {
            EpicInstaller.load(context)
            val installed = if (epicId != null) EpicInstaller.installed.value[epicId]
            else matchingInstall(EpicInstaller.installed.value.values) { it.dir }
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
