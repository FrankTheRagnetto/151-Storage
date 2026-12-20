package com.the151universe.storage.sort

import java.io.File

/** Sul telefono: `lstat` di Android (la copia del cloud sta nei dati dell'app, un disco vero con inode stabili). */
actual fun identitaFile(f: File): Pair<Long, Long>? = try {
    android.system.Os.lstat(f.path).let { it.st_dev to it.st_ino }
} catch (_: Exception) { null }
