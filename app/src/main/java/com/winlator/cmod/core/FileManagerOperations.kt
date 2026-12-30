package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

internal object FileManagerOperations {
    fun validName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
        '/' !in name && '\u0000' !in name

    fun rename(file: File, name: String) {
        require(validName(name))
        Files.move(file.toPath(), file.toPath().resolveSibling(name))
    }

    fun delete(file: File) {
        // Wine folders can contain links to entire drives. Never descend into them.
        Files.walkFileTree(file.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(path: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(path)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(path: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(path)
                return FileVisitResult.CONTINUE
            }
        })
    }
}
