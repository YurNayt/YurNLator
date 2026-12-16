package com.winlator.cmod.contents

import java.io.File
import java.security.MessageDigest

/** Import the pcengine pair only. A GameHub dump may also contain a loader, Turnip
 * and a different usr_GameScopeV2.so, none of which belong in the shared runtime. */
internal object GameScopeWrapper {
    const val PREFIX = "gamescope-v2-"
    const val LIBRARY = "libGameScopeV2.so"
    const val COMPAT = "libgamescope_driver_compat.so"
    const val ICD = "share/vulkan/gamescope-v2.json"

    // A relative SONAME resolves via the same usr/lib search path as the stock ICD.
    private const val MANIFEST = """{"file_format_version":"1.0.0","ICD":{"library_path":"libGameScopeV2.so","api_version":"1.3.216"}}"""

    /** Returns null for ordinary wrappers. Reject ambiguous or incomplete GameScope dumps. */
    fun normalize(source: File, usr: File): String? {
        val candidates = source.walkTopDown().filter { it.isFile && it.name == LIBRARY }.toList()
        if (candidates.isEmpty()) return null
        val main = candidates.single()
        val compat = main.resolveSibling(COMPAT)
        val digest = MessageDigest.getInstance("SHA-256")
        val lib = usr.resolve("lib")
        require(lib.mkdirs())
        for (file in listOf(main, compat)) {
            require(file.isFile && file.length() in 64L..(32L shl 20))
            val data = file.readBytes()
            // ELF64, little endian, shared object, AArch64.
            require(data.take(6) == listOf<Byte>(127, 69, 76, 70, 2, 1) &&
                data[16] == 3.toByte() && data[17] == 0.toByte() &&
                data[18] == 183.toByte() && data[19] == 0.toByte())
            val symbol = if (file == main) "vk_icdGetInstanceProcAddr" else "gamescope_initialize_driver_compat"
            require(data.toString(Charsets.ISO_8859_1).contains(symbol))
            digest.update(data)
            lib.resolve(file.name).writeBytes(data)
        }
        val manifest = usr.resolve(ICD)
        require(manifest.parentFile!!.mkdirs())
        manifest.writeText(MANIFEST)
        // Different pcengine builds can coexist and must invalidate the launch marker.
        return PREFIX + digest.digest().take(6).joinToString("") { "%02x".format(it) }
    }
}
