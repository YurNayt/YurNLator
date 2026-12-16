package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import com.winlator.cmod.core.Cross86Import
import com.winlator.cmod.core.Cross86Runtime
import com.winlator.cmod.core.FileUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** Only infer layouts whose runtime destinations are known to ContentsManager. */
object LocalPackages {
    private fun files(dir: File) = dir.walkTopDown()
        .onEnter { !Files.isSymbolicLink(it.toPath()) && it.name != "__MACOSX" }
        .filter { !Files.isSymbolicLink(it.toPath()) && it.isFile && !it.name.startsWith("._") }

    fun cross86(context: Context, uri: Uri): String {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "cross-").toFile()
        try {
            LocalArchive.extract(context, uri, dir)
            val parts = files(dir).filter { Cross86Import.isComponent(it.name) }.toList()
            require(parts.size == 3 && parts.map { it.parent }.distinct().size == 1)
            return Cross86Import.install(Cross86Runtime.importRoot(context), parts.map { it.name },
                parts.map { Cross86Import.Source { it.inputStream() } })
        } finally { FileUtils.delete(dir) }
    }

    @JvmStatic
    fun driver(context: Context, uri: Uri, dir: File): File {
        LocalArchive.extract(context, uri, dir, driver = true)
        val all = files(dir).toList()
        val meta = all.filter { it.name == "meta.json" }
        require(meta.size <= 1)
        val json = meta.singleOrNull()?.let { JSONObject(it.readText()) } ?: JSONObject()
        val library = json.optString("libraryName").substringAfterLast('/')
        val libs = all.filter { it.name.endsWith(".so") }
        val lib = if (library.isNotBlank()) libs.single { it.name == library }
            else libs.singleOrNull { it.name.contains(Regex("vulkan|turnip|panvk|freedreno", RegexOption.IGNORE_CASE)) }
                ?: libs.single()
        if (library.isBlank()) require(arm64Elf(lib)) { "Expected ARM64 driver" }
        val root = requireNotNull(lib.parentFile)
        val name = json.optString("name").trim().ifBlank { LocalArchive.name(context, uri) }
        require(name !in listOf(".", "..", "tmp") && name.none { it in "/\\\u0000" })
        json.put("libraryName", lib.name).put("name", name)
        if (!json.has("driverVersion")) json.put("driverVersion", name)
        root.resolve("meta.json").writeText(json.toString())
        return root
    }

    private fun arm64Elf(file: File) = RandomAccessFile(file, "r").use {
        if (it.readInt() != 0x7f454c46 || it.read() != 2 || it.read() != 1) return false
        it.seek(18)
        it.read() == 183 && it.read() == 0
    }

    @JvmStatic
    fun component(context: Context, uri: Uri, dir: File) {
        LocalArchive.extract(context, uri, dir, 6L * 1024 * 1024 * 1024)
        val profiles = files(dir).filter { it.name == "profile.json" }.toList()
        if (dir.resolve("profile.json").isFile) return
        val base = profiles.singleOrNull()?.parentFile ?: run {
            require(profiles.isEmpty())
            var root = dir
            while (true) {
                val child = root.listFiles()?.singleOrNull() ?: break
                if (!child.isDirectory || Files.isSymbolicLink(child.toPath())) break
                root = child
            }
            root
        }
        if (base != dir) {
            require(!dir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }
                .any { Files.isSymbolicLink(it.toPath()) })
            val moved = File(dir.parentFile, "local-${System.nanoTime()}")
            require(base.renameTo(moved))
            FileUtils.delete(dir)
            require(moved.renameTo(dir))
        }
        if (!dir.resolve("profile.json").isFile) {
            dir.resolve("profile.json").writeText(infer(dir, LocalArchive.name(context, uri)).toString())
        }
    }

    internal fun infer(dir: File, name: String): JSONObject {
        val result = JSONObject().put("versionName", name).put("versionCode", 0).put("description", name)
        val mappings = JSONArray()
        result.put("files", mappings)
        if (dir.resolve("bin").isDirectory && dir.resolve("lib").isDirectory &&
            dir.resolve("prefixPack.txz").isFile) {
            return result.put("type", if (name.contains("proton", true)) "Proton" else "Wine")
                .put("wine", JSONObject().put("binPath", "bin").put("libPath", "lib")
                    .put("prefixPack", "prefixPack.txz"))
        }
        val layouts = mapOf(
            "DXVK" to ContentsManager.DXVK_TRUST_FILES,
            "VKD3D" to ContentsManager.VKD3D_TRUST_FILES,
            "FEXCore" to ContentsManager.FEXCORE_TRUST_FILES,
            "Box64" to ContentsManager.BOX64_TRUST_FILES,
            "WOWBox64" to ContentsManager.WOWBOX64_TRUST_FILES
        )
        val types = mutableSetOf<String>()
        val used = mutableSetOf<String>()
        for (file in files(dir)) {
            val leaf = file.name.lowercase()
            for ((type, paths) in layouts) {
                val targets = paths.filter { it.substringAfterLast('/') == leaf }
                if (targets.isEmpty()) continue
                val target = if (leaf.endsWith(".dll")) {
                    val machine = peMachine(file)
                    if (targets.size == 1) {
                        require(machine in listOf(0xaa64, 0xa641, 0xa64e))
                        targets.single()
                    } else targets.single { it.contains("syswow64") == (machine == 0x14c) }
                } else {
                    require(arm64Elf(file))
                    targets.single()
                }
                require(used.add(target)) { "Multiple versions of $leaf" }
                types.add(type)
                mappings.put(JSONObject().put("source", file.relativeTo(dir).path).put("target", target))
            }
        }
        require(types.size == 1) { "Unknown or mixed component package" }
        return result.put("type", types.single())
    }

    private fun peMachine(file: File): Int = RandomAccessFile(file, "r").use {
        require(it.readUnsignedShort() == 0x4d5a)
        it.seek(60)
        it.seek(Integer.reverseBytes(it.readInt()).toLong())
        require(it.readInt() == 0x50450000)
        val machine = java.lang.Short.reverseBytes(it.readShort()).toInt() and 0xffff
        require(machine in listOf(0x14c, 0x8664, 0xaa64, 0xa641, 0xa64e))
        machine
    }
}
