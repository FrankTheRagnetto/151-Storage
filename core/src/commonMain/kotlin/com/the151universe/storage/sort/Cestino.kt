package com.the151universe.storage.sort

import java.io.File

/**
 * Come rimettere a posto un file cancellato. `locale` = stava in `_trash` della madre;
 * altrimenti il cestino del sistema: [info] è il suo biglietto (`.trashinfo`), che sparisce quando torna.
 */
data class Biglietto(val locale: Boolean, val file: String, val orig: String, val info: String = "")

/** Il cestino del sistema. Sul PC `gio trash` col suo biglietto (freedesktop); null = buttato ma senza biglietto. Errore = [SortException]. */
expect fun nelCestinoDelSistema(f: File): Biglietto?
