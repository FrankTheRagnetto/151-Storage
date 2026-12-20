package com.the151universe.storage

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import java.io.File
import java.io.IOException

/**
 * Le operazioni sui file del TELEFONO (Telefono, Media, Documenti): rinomina, sposta, copia, info, apri con.
 * Mai sopra un file che c'è: il nome libero « (1)» come per il cloud. Copiare = `.part` + dimensione + rename.
 * Dopo ogni cambio si avvisa MediaStore, così la Galleria e le altre app vedono il nome e il posto nuovi.
 */
object PhoneOps {
    fun rename(ctx: Context, f: File, newName: String): File {
        val clean = newName.trim().replace('/', '-')
        if (clean.isEmpty() || clean.startsWith('.')) throw IOException("Not a valid name")
        val dest = File(f.parentFile, clean)
        if (dest.exists()) throw IOException("«$clean» is already in this folder")
        if (!f.renameTo(dest)) throw IOException("The phone won't let «${f.name}» be renamed")
        scan(ctx, f, dest)
        return dest
    }

    /** Sposta o copia [src] dentro [destDir]; torna il file arrivato. Una cartella va con tutto quello che contiene. */
    fun transfer(ctx: Context, src: File, destDir: File, copy: Boolean): File {
        if (src.isDirectory && destDir.absolutePath.startsWith(src.absolutePath + "/") || destDir == src) throw IOException("A folder can't go inside itself")
        if (!copy && src.parentFile == destDir) return src
        destDir.mkdirs()
        val dest = File(destDir, freeName(src.name) { File(destDir, it).exists() })
        if (!copy && src.renameTo(dest)) { scan(ctx, src, dest); return dest }
        // altro disco (memoria ↔ SD) o copia: si copia davvero, e per spostare si cancella l'originale solo dopo
        copyTree(src, dest)
        if (!copy) { if (!src.deleteRecursively()) throw IOException("Copied, but the original can't be deleted") }
        scan(ctx, src, dest)
        return dest
    }

    private fun copyTree(src: File, dest: File) {
        if (src.isDirectory) {
            dest.mkdirs()
            // i file nel cestino di Android restano dove sono: una copia non li porta con sé
            src.listFiles()?.forEach { if (!Trashed.isTrashed(it.name)) copyTree(it, File(dest, it.name)) }
            return
        }
        val part = File(dest.parentFile, dest.name + ".part")
        src.inputStream().use { i -> part.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        if (part.length() != src.length()) { part.delete(); throw IOException("Incomplete copy: ${src.name}") }
        if (!part.renameTo(dest)) { part.delete(); throw IOException("Can't be written: ${dest.name}") }
        dest.setLastModified(src.lastModified())
    }

    private fun scan(ctx: Context, vararg files: File) {
        val paths = files.flatMap { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile }.map { it.path }.toList() else listOf(f.path) }
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(ctx.applicationContext, paths.take(500).toTypedArray(), null, null)
    }

    /** «Photo JPG», «Word»… la regola comune ([Tipi.tipoDetto], la stessa del PC). */
    fun kindLabel(name: String): String = Tipi.tipoDetto(name)

    /** «Memoria interna › DCIM/Camera» invece di «/storage/emulated/0/DCIM/Camera». */
    fun placeLabel(path: String): String {
        val folder = Storage.folderLabel(path)
        return if (folder == "Internal storage") folder else if (folder.startsWith("SD")) folder.replace(" · ", " › ") else "Internal storage › $folder"
    }

    /** Le righe dell'«Info» di un file o di una cartella del telefono. */
    fun info(ctx: Context, f: File): String = buildList {
        if (f.isDirectory) {
            val all = f.walkTopDown().filter { it.isFile }.toList()
            add(plural(all.size, "file", "files") + " · " + Sizes.short(all.sumOf { it.length() }))
        } else {
            add(Sizes.short(f.length()) + " · " + kindLabel(f.name))
            if (Thumbs.isMedia(f.name)) add("Taken: " + Dates.withTime(ShotDate.of(f.path, f.name, Thumbs.mimeOf(f.name), 0, f.lastModified())))
        }
        add("Modified: " + Dates.withTime(f.lastModified()))
        add(placeLabel(f.absolutePath))
        if (Uploads.isUploaded(ctx, f.absolutePath, f.length())) add(ctx.getString(R.string.already_in_cloud))
        if (Favorites.has(ctx, Favorites.phone(f.absolutePath))) add("★ In favourites")
    }.joinToString("\n")
}

/** Dialoghi comuni: chiedere un nome, mostrare l'info, «apri con». */
object Ask {
    fun name(act: AppCompatActivity, title: Int, start: String, onOk: (String) -> Unit) {
        val input = EditText(act).apply {
            setSingleLine(); setText(start)
            // il nome senza estensione già scelto: si scrive subito sopra
            val dot = start.lastIndexOf('.').takeIf { it > 0 } ?: start.length
            setSelection(0, dot)
        }
        val box = FrameLayout(act).apply { setPadding(act.dp(22), act.dp(8), act.dp(22), 0); addView(input) }
        val d = MaterialAlertDialogBuilder(act).setTitle(title).setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() && it != start }?.let(onOk) }
            .show()
        input.requestFocus()
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    fun info(act: AppCompatActivity, title: String, body: String) {
        // #sg06 onda 2: «★ In favourites» con la stella vera (ic_star), non il glifo
        MaterialAlertDialogBuilder(act).setTitle(title).setMessage(Icone.dentro(act, body, "★", R.drawable.ic_star,
            androidx.core.content.ContextCompat.getColor(act, R.color.ink), act.resources.getDimensionPixelSize(R.dimen.text_prose)))
            .setPositiveButton(R.string.ok, null).show()
    }

    /** «Apri con»: la scelta di Android, senza di noi. */
    fun openWith(act: AppCompatActivity, uri: Uri, mime: String, name: String) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(name, uri)
        val chooser = Intent.createChooser(i, act.getString(R.string.open_with))
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(
                android.content.ComponentName(act, ViewerActivity::class.java), android.content.ComponentName(act, MediaActivity::class.java)))
        try { act.startActivity(chooser) } catch (_: Exception) { Toast.makeText(act, R.string.error_open, Toast.LENGTH_LONG).show() }
    }

    /** una frase alla volta,
     *  la nuova prende SUBITO il posto della vecchia. Solo dal filo dello schermo (come sempre). */
    fun toast(ctx: Context, msg: String) {
        ultimo?.cancel()
        ultimo = Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_LONG).also { it.show() }
    }
    private var ultimo: Toast? = null
}

/**
 * Preferiti (la stella): file e cartelle del telefono («phone:/storage/…») e del cloud («cloud:Photos/…»).
 */
/**
 * Le stelle. Quelle sulle cose del telefono stanno qui (preferenze «favorites»); quelle sulle cose del cloud stanno in
 * [Stelle] (pezzo comune col PC, #sd29): sul telefono E nel cloud, così il PC le vede e il telefono vede quelle del PC.
 * Le stelle del cloud messe prima restano anche nelle preferenze, intatte: sono il testimone del passaggio.
 */
object Favorites {
    private const val PREFS = "favorites"
    fun phone(path: String) = Chiavi.telefono(path)
    /** Le cartelle del cloud finiscono con «/», così nei Preferiti si riaprono come cartelle. */
    fun cloud(path: String, isDir: Boolean = false) = Chiavi.cloud(path, isDir)

    @Volatile private var stelle: Stelle? = null
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Una stella del cloud cambiata qui sale subito (in sottofondo); senza rete sale al prossimo giro del Cloud. */
    private fun spingi(ctx: Context) {
        val app = ctx.applicationContext
        io.execute { try { Clouds.drive(app)?.let { stelle(app).allinea(it) } } catch (_: Exception) {} }
    }

    /** Le stelle del cloud; la prima volta ci entrano quelle che il telefono aveva già. */
    fun stelle(ctx: Context): Stelle = stelle ?: synchronized(this) {
        stelle ?: Stelle(ctx.applicationContext.filesDir).also { s ->
            if (!s.esiste()) s.importa(saved(ctx).filter { it.startsWith(Chiavi.CLOUD) })
            Stelle.attive = s // CloudState.moved porta le stelle dietro a file e cartelle spostati
            stelle = s
        }
    }

    /** Il testo salvato e ciò che se ne legge: ogni cella chiedeva la sua stella rileggendo tutto il JSON. */
    @Volatile private var letto: Triple<String, List<String>, Pair<List<String>, Set<String>>>? = null
    private fun lettura(ctx: Context): Triple<String, List<String>, Pair<List<String>, Set<String>>> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("keys", "[]") ?: "[]"
        letto?.let { if (it.first == raw) return it }
        val l = try { JSONArray(raw).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
        val ph = l.filter { !it.startsWith(Chiavi.CLOUD) }
        return Triple(raw, l, ph to ph.toHashSet()).also { letto = it }
    }
    private fun saved(ctx: Context): List<String> = lettura(ctx).second

    private fun phoneKeys(ctx: Context) = lettura(ctx).third.first

    private fun savePhone(ctx: Context, keys: List<String>, now: Boolean) {
        // le stelle del cloud di prima restano scritte com'erano (testimone), solo quelle del telefono cambiano
        val old = saved(ctx).filter { it.startsWith(Chiavi.CLOUD) }
        val e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("keys", JSONArray(keys + old).toString())
        if (now) e.commit() else e.apply()
    }

    fun all(ctx: Context): List<String> = phoneKeys(ctx) + stelle(ctx).tutte()

    fun has(ctx: Context, key: String) = if (key.startsWith(Chiavi.CLOUD)) stelle(ctx).ha(key) else key in lettura(ctx).third.second

    /** Mette o toglie; torna true se adesso è preferito. */
    fun toggle(ctx: Context, keys: List<String>): Boolean {
        val add = keys.any { !has(ctx, it) }
        val (cloud, phone) = keys.partition { it.startsWith(Chiavi.CLOUD) }
        if (cloud.isNotEmpty()) { stelle(ctx).metti(cloud, add); spingi(ctx) }
        if (phone.isNotEmpty()) {
            val cur = phoneKeys(ctx).toMutableList()
            if (add) phone.forEach { if (it !in cur) cur += it } else cur.removeAll(phone.toSet())
            savePhone(ctx, cur, now = false)
        }
        return add
    }

    /** Mette (senza mai togliere): per i preferiti di un altro programma portati nelle stelle; mai sopra una scelta fatta altrove. */
    fun add(ctx: Context, key: String) {
        if (key.startsWith(Chiavi.CLOUD)) { stelle(ctx).importa(listOf(key)); return }
        val cur = phoneKeys(ctx)
        if (key !in cur) savePhone(ctx, cur + key, now = true)
    }

    /** Le date sistemate a mano salgono subito (in sottofondo), come le stelle. */
    fun spingiDate(ctx: Context) {
        val app = ctx.applicationContext
        io.execute { try { Clouds.drive(app)?.let { RegistroDate.attivo?.allinea(it) } } catch (_: Exception) {} }
    }

    fun rename(ctx: Context, old: String, new: String) {
        if (old.startsWith(Chiavi.CLOUD)) {
            spingiDate(ctx) // la data sistemata a mano l'ha già spostata CloudState.moved: sale subito
            stelle(ctx).sposta(old, new); spingi(ctx); return
        }
        // anche le stelle DENTRO una cartella del telefono rinominata o spostata (prima solo la chiave esatta)
        val preOld = old.trimEnd('/') + "/"
        savePhone(ctx, phoneKeys(ctx).map { if (it == old) new else if (it.startsWith(preOld)) new.trimEnd('/') + "/" + it.removePrefix(preOld) else it }, now = false)
        Giudice.spostato(old, new) // il ✓ del file del telefono lo segue, come la stella
        // e la data sistemata a mano e i ✓ di tutta la cartella (prima restavano sulle chiavi vecchie: il file
        // rinominato perdeva la data sistemata e tornava «da giudicare»)
        val kOld = Giudice.chiaveFile(old.removePrefix(Chiavi.TELEFONO)); val kNew = Giudice.chiaveFile(new.removePrefix(Chiavi.TELEFONO))
        RegistroDate.attivo?.let { it.sposta(kOld, kNew); it.spostaCartella(kOld, kNew) }
        Visti.attivo?.spostaCartella(kOld, kNew)
    }
}
