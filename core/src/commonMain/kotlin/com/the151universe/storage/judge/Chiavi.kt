package com.the151universe.storage

/**
 * #cc13 (b7) le chiavi che date, ✓, stelle e Preferiti usano per un file, in UN posto (prima scritte a mano in più di
 * dieci punti di telefono, core e PC). Il FORMATO è intoccabile: sta nei file dell'utente e nel cloud (registro delle date,
 * visti, stelle), qui si sposta solo il codice. ChiaviTest vieta i prefissi scritti a mano fuori da qui.
 *  - «cloud:<percorso>»: un file del cloud, uguale su ogni apparecchio; [cloud] toglie le «/» ai lati, una cartella dei
 *    Preferiti finisce con «/»;
 *  - «file:<percorso intero>»: un file del PC o del telefono, resta sull'apparecchio (date, ✓);
 *  - «pc:<percorso intero>»: una stella del PC (cartella con «/»);
 *  - «phone:<percorso intero>»: un Preferito del telefono.
 */
object Chiavi {
    const val CLOUD = "cloud:"
    const val FILE = "file:"
    const val PC = "pc:"
    const val TELEFONO = "phone:"

    fun cloud(path: String, cartella: Boolean = false) = CLOUD + path.trim('/') + if (cartella) "/" else ""
    fun file(path: String) = FILE + path
    fun pc(path: String, cartella: Boolean = false) = PC + path + if (cartella) "/" else ""
    fun telefono(path: String) = TELEFONO + path
}
