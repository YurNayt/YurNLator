package com.winlator.cmod.ui.shortcut

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameFiles
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/** Which program a library entry starts, and changing it. */
object ShortcutExe {
    /** The drives a game can be on: C: (the container's own) and the container's mapped drives. */
    fun drives(container: Container): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        out += "C:" to File(container.rootDir, ".wine/drive_c")
        for (d in container.drivesIterator()) {
            val letter = d[0]?.trim()?.uppercase(Locale.ROOT) ?: continue
            val path = d[1]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (letter == "C") continue
            out += "$letter:" to File(path)
        }
        return out
    }

    /** The program the entry starts now, as a file on the phone; null when it can't be found. */
    fun current(shortcut: Shortcut): File? = GameFiles.executable(shortcut)

    /** The Windows path of [file], "D:\Games\x.exe", or its phone path when no drive holds it. */
    fun windowsPath(container: Container, file: File): String {
        val abs = file.absolutePath
        for ((letter, root) in drives(container)) {
            val r = root.absolutePath.trimEnd('/')
            if (abs == r || abs.startsWith("$r/")) return letter + "\\" + abs.substring(r.length).trimStart('/').replace('/', '\\')
        }
        return abs
    }

    /** Updates only the Desktop Entry command, then returns a freshly parsed shortcut. */
    fun change(shortcut: Shortcut, exe: File): Shortcut? {
        val desktop = shortcut.file
        if (!desktop.isFile || !exe.isFile) return null

        return try {
            val original = String(Files.readAllBytes(desktop.toPath()), StandardCharsets.UTF_8)
            val updated = withExecutable(original, exe.absolutePath) ?: return null
            val parent = desktop.parentFile ?: return null
            val temporary = Files.createTempFile(parent.toPath(), "yurn-exe-", ".tmp")
            try {
                Files.write(temporary, updated.toByteArray(StandardCharsets.UTF_8))
                temporary.toFile().setReadable(desktop.canRead(), false)
                temporary.toFile().setWritable(desktop.canWrite(), false)
                try {
                    Files.move(temporary, desktop.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary, desktop.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }

            if (String(Files.readAllBytes(desktop.toPath()), StandardCharsets.UTF_8) != updated) return null
            Shortcut(shortcut.container, desktop).takeIf { fresh ->
                fresh.recordId == shortcut.recordId && executablePart(fresh.path) == exe.absolutePath
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Replaces only Exec in Desktop Entry, preserving every other line and its line ending. */
    @JvmStatic
    fun withExecutable(contents: String, executable: String): String? {
        val lines = splitLines(contents)
        val newline = lines.firstOrNull { it.ending.isNotEmpty() }?.ending ?: "\n"
        var desktopHeader = -1
        var desktopEnd = lines.size
        for (index in lines.indices) {
            val trimmed = lines[index].text.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (trimmed == "[Desktop Entry]") {
                    desktopHeader = index
                    desktopEnd = lines.size
                    for (next in index + 1 until lines.size) {
                        val nextText = lines[next].text.trim()
                        if (nextText.startsWith("[") && nextText.endsWith("]")) {
                            desktopEnd = next
                            break
                        }
                    }
                    break
                }
            }
        }

        if (desktopHeader < 0) {
            val prefix = if (contents.isEmpty()) "" else if (lines.lastOrNull()?.ending.isNullOrEmpty()) newline else ""
            return contents + prefix + "[Desktop Entry]" + newline + execValue(executable, null) + newline
        }

        var execIndex = -1
        for (index in desktopHeader + 1 until desktopEnd) {
            val line = lines[index].text
            if (line.trimStart().startsWith("Exec=")) {
                execIndex = index
                break
            }
        }
        if (execIndex >= 0) {
            val originalLine = lines[execIndex].text
            val leading = originalLine.takeWhile(Char::isWhitespace)
            val oldValue = originalLine.trimStart().substringAfter("Exec=", "")
            lines[execIndex] = DesktopLine(leading + execValue(executable, oldValue), lines[execIndex].ending)
        } else {
            val header = lines[desktopHeader]
            if (header.ending.isEmpty()) lines[desktopHeader] = header.copy(ending = newline)
            lines.add(desktopHeader + 1, DesktopLine(execValue(executable, null), newline))
        }
        return lines.joinToString("") { it.text + it.ending }
    }

    private fun execValue(executable: String, previous: String?): String {
        if (previous == null) return "Exec=wine \"$executable\""
        val wineAt = previous.lastIndexOf("wine ")
        val prefix = if (wineAt >= 0) previous.substring(0, wineAt + 5) else "wine "
        val command = if (wineAt >= 0) previous.substring(wineAt + 5) else ""
        val argumentStart = if (command.trimStart().startsWith("\"")) {
            command.indexOf('"', command.indexOf('"') + 1).takeIf { it >= 0 }?.plus(1)
        } else {
            command.indexOfFirst(Char::isWhitespace).takeIf { it >= 0 }
        }
        val arguments = argumentStart?.let { command.substring(it) }.orEmpty()
        return "Exec=" + prefix + "\"$executable\"" + arguments
    }

    private fun executablePart(path: String): String {
        val trimmed = path.trim()
        if (trimmed.startsWith('"')) {
            val close = trimmed.indexOf('"', 1)
            if (close > 0) return trimmed.substring(1, close)
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        val end = listOf(".exe", ".bat", ".cmd", ".msi", ".lnk")
            .mapNotNull { ext -> lower.indexOf(ext).takeIf { it >= 0 }?.plus(ext.length) }
            .minOrNull()
        return if (end == null) trimmed else trimmed.substring(0, end).trim()
    }

    private data class DesktopLine(val text: String, val ending: String)

    private fun splitLines(contents: String): MutableList<DesktopLine> {
        val result = ArrayList<DesktopLine>()
        var start = 0
        var index = 0
        while (index < contents.length) {
            if (contents[index] == '\n' || contents[index] == '\r') {
                val ending = if (contents[index] == '\r' && index + 1 < contents.length && contents[index + 1] == '\n') "\r\n" else contents[index].toString()
                result += DesktopLine(contents.substring(start, index), ending)
                index += ending.length
                start = index
            } else index++
        }
        if (start < contents.length) result += DesktopLine(contents.substring(start), "")
        return result
    }
}
