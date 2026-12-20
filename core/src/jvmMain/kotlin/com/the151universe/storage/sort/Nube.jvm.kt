package com.the151universe.storage.sort

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Sul PC: gli attributi «unix» di Java (come `Nuvola.st`). */
actual fun identitaFile(f: File): Pair<Long, Long>? = try {
    val a = Files.readAttributes(f.toPath(), "unix:ino,dev", LinkOption.NOFOLLOW_LINKS)
    (a["dev"] as Number).toLong() to (a["ino"] as Number).toLong()
} catch (_: Exception) { null }
