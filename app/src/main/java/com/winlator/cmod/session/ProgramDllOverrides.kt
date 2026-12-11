package com.winlator.cmod.session

import android.util.Log
import com.winlator.cmod.components.offline.WineRegistryFile
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameFiles
import com.winlator.cmod.core.ShortcutCommand
import com.winlator.cmod.core.WineRegistryEditor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A game's own per-program DLL choices (advanced shortcut settings): for one exe of the game, a
 * DLL loads Wine's build, the Windows one, or none. Wine's AppDefaults\<exe>\DllOverrides, so a
 * launcher can differ from the game it starts. Stored as the shortcut's "dllOverrides" extra; what
 * was written last time is remembered so removed entries leave the registry too.
 */
object ProgramDllOverrides {
    const val KEY = "dllOverrides"
    const val APPLIED = "dllOverridesApplied"

    /** Wine override value: "builtin", "native,builtin" or "" (disabled). */
    data class Entry(val exe: String, val dll: String, val mode: String)

    @JvmStatic
    fun read(shortcut: Shortcut?): List<Entry> = runCatching {
        val a = JSONArray(shortcut?.getExtra(KEY).orEmpty().ifEmpty { "[]" })
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val exe = o.optString("exe").trim(); val dll = o.optString("dll").trim().removeSuffix(".dll")
            if (exe.isEmpty() || dll.isEmpty()) null else Entry(exe, dll, o.optString("mode", "builtin"))
        }
    }.getOrDefault(emptyList())

    @JvmStatic
    fun save(shortcut: Shortcut, list: List<Entry>) {
        shortcut.putExtra(KEY, encode(list))
        shortcut.saveData()
    }

    private fun encode(list: List<Entry>): String? {
        if (list.isEmpty()) return null
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("exe", it.exe).put("dll", it.dll).put("mode", it.mode)) }
        return array.toString()
    }

    private fun key(exe: String) = "Software\\Wine\\AppDefaults\\$exe\\DllOverrides"
    private val moduleName = Regex("""\*?[A-Za-z0-9_][A-Za-z0-9_.-]*""")

    /** Copy the program's settings from the source prefix. The new Wine applies them at launch. */
    @JvmStatic
    fun forClone(shortcut: Shortcut): String? {
        val executable = ShortcutCommand.parse(shortcut.path).executable.replace('\\', '/').substringAfterLast('/')
        val isLauncher = executable.equals("Launcher.exe", true)
        val isRdr2 = executable.equals("RDR2.exe", true)
        val companion = when {
            isLauncher -> "RDR2.exe"
            isRdr2 -> "Launcher.exe"
            else -> null
        }
        val sibling = companion?.let { name ->
            GameFiles.executable(shortcut)?.parentFile?.listFiles()?.firstOrNull {
                it.isFile && it.name.equals(name, true)
            }?.name
        }
        val rdr2 = isRdr2 || (isLauncher && sibling != null)
        val programs = listOfNotNull(executable, sibling).filter { it.endsWith(".exe", true) }
        val file = File(shortcut.container.rootDir, ".wine/user.reg")
        val prefix = if (programs.isNotEmpty() && file.isFile) {
            try {
                WineRegistryFile(file)
            } catch (error: java.io.IOException) {
                Log.w("ProgramDllOverrides", "Reading source DLL rules for clone", error)
                null
            }
        } else null
        return encode(mergeForClone(read(shortcut), programs, rdr2) { exe ->
            prefix?.stringValues(key(exe)).orEmpty()
        })
    }

    internal fun mergeForClone(explicit: List<Entry>, programs: List<String>, rdr2: Boolean,
                               readRules: (String) -> Map<String, String>): List<Entry> {
        fun Entry.isFor(exe: String, module: String): Boolean =
            this.exe.equals(exe, true) &&
                dll.removePrefix("*").equals(module.removePrefix("*"), true)

        val entries = explicit.toMutableList()
        if (rdr2 && explicit.none { it.isFor("RDR2.exe", "vulkan-1") }) {
            entries += Entry("RDR2.exe", "vulkan-1", "builtin")
        }
        for (exe in programs) {
            if (exe.contains('\\') || exe.contains('|') || exe.contains(';')) continue
            for ((dll, value) in readRules(exe)) {
                if (!moduleName.matches(dll)) continue
                val module = dll.removeSuffix(".dll")
                if (entries.any { it.isFor(exe, module) }) continue
                val modes = value.lowercase(java.util.Locale.ROOT).split(',').map(String::trim)
                val mode = modes.joinToString(",") {
                    when (it) {
                        "n", "native" -> "native"
                        "b", "builtin" -> "builtin"
                        "" -> ""
                        else -> "?"
                    }
                }
                if (mode in setOf("", "native", "builtin", "native,builtin", "builtin,native")) {
                    entries += Entry(exe, module, mode)
                }
            }
        }
        return entries
    }

    /** Before Wine starts. */
    @JvmStatic
    fun beforeLaunch(container: Container?, shortcut: Shortcut?) {
        if (container == null || shortcut == null) return
        val now = read(shortcut)
        val before = shortcut.getExtra(APPLIED).split(';').filter { it.contains('|') }
        if (now.isEmpty() && before.isEmpty()) return
        runCatching {
            val editor = WineRegistryEditor(File(container.rootDir, ".wine/user.reg"))
            editor.use { reg ->
                val keep = now.map { "${it.exe}|${it.dll}" }.toSet()
                before.filter { it !in keep }.forEach { reg.removeValue(key(it.substringBefore('|')), it.substringAfter('|')) }
                now.forEach { reg.setStringValue(key(it.exe), it.dll, it.mode) }
            }
            check(editor.wasSuccessful()) { "Could not apply program DLL rules" }
            shortcut.putExtra(APPLIED, now.joinToString(";") { "${it.exe}|${it.dll}" }.ifEmpty { null })
            shortcut.saveData()
            if (now.isNotEmpty()) Log.i("ProgramDllOverrides", now.joinToString { "${it.exe}: ${it.dll}=${it.mode.ifEmpty { "disabled" }}" })
        }.onFailure { Log.w("ProgramDllOverrides", "registry", it) }
    }
}
