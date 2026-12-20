package com.the151universe.storage

import java.io.File
import java.net.URLDecoder

/**
 * #cc13 (b9) il cestino del computer (standard freedesktop) letto in UN posto per il PC: il cestino di casa, i biglietti
 * `info/<nome>.trashinfo` (`Path=` codificato come un URL, `DeletionDate=` in ora locale) e la cosa buttata in
 * `files/<nome>`. Prima tre lettori (il posto «Trash» del PC, l'Undo di This PC, il biglietto di `gio trash`), ognuno coi
 * suoi tagli. Scrivere un biglietto lo fa sempre `gio trash`, mai l'app. TrashinfoTest vieta un altro lettore.
 */
object Trashinfo {
    /** Un biglietto: [nome] = il nome in `files/` e in `info/`, [path] come sta scritto (relativo nei cestini in cima a un disco). */
    class Voce(val nome: String, val path: String, val quando: String?, val biglietto: File)

    /** Il cestino di casa: `$XDG_DATA_HOME/Trash`, se no `~/.local/share/Trash` (come GLib). */
    fun casa(): File = File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "Trash")

    /** «+» resta «+»: nel Path il + non vuol dire spazio. Una codifica rotta resta com'è. */
    fun decodifica(s: String): String = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { s }

    /** Il nome della cosa buttata a cui va [ti]. */
    fun nome(ti: File) = ti.name.removeSuffix(".trashinfo")

    /** Via il biglietto di [nome] dal cestino [dir] (dopo che la cosa è tornata o è andata per sempre). */
    fun via(dir: File, nome: String) = File(dir, "info/$nome.trashinfo").delete()

    /** Un biglietto letto; null = illeggibile o senza `Path=`. */
    fun leggi(ti: File): Voce? {
        val righe = try { ti.readLines() } catch (_: Exception) { return null }
        val path = righe.firstOrNull { it.startsWith("Path=") }?.removePrefix("Path=")?.trim()?.let(::decodifica) ?: return null
        val quando = righe.firstOrNull { it.startsWith("DeletionDate=") }?.removePrefix("DeletionDate=")?.trim()
        return Voce(nome(ti), path, quando, ti)
    }

    /** I biglietti di un cestino [dir] (quello che contiene `info/` e `files/`). */
    fun biglietti(dir: File): List<File> = File(dir, "info").listFiles { x -> x.name.endsWith(".trashinfo") }?.toList() ?: emptyList()

    /** La cosa buttata di [v] nel cestino [dir]. */
    fun dentro(dir: File, v: Voce) = File(dir, "files/" + v.nome)
}
