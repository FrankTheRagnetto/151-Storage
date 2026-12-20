package com.the151universe.storage.sort

import java.io.File

/** Il telefono non ha un cestino di sistema per i file: il Sorter sul telefono (tappa 3) userà «Safe». */
actual fun nelCestinoDelSistema(f: File): Biglietto? =
    throw SortException("This phone has no system Trash for files: choose Safe in the settings.")
