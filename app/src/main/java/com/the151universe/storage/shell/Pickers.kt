package com.the151universe.storage

import android.graphics.Typeface
import android.os.Environment
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Un albero di cartelle da sfogliare nel dialogo comune ([SceltaCartelle]): il cloud ([FolderPicker]) o il telefono
 * ([PhonePicker]). Una cartella è il suo percorso; null = la cima (i posti del telefono), quando c'è.
 */
internal interface Albero {
    /** Le sottocartelle di [k], già in ordine. Fuori dal thread principale. */
    fun figli(k: String?): List<String>
    /** La cartella sopra [k]; [k] stessa se è già la cima (niente riga «⟵»). */
    fun su(k: String?): String?
    fun cima(k: String?): Boolean
    /** Il nome da mostrare di [k] (riga e titolo). */
    fun nome(k: String?): String
    /** Dove sta [k], in parole: «Foto › 2024». */
    fun dove(k: String): String
    /** Si può spostare qui? (la cima dei posti del telefono no) */
    fun scegliibile(k: String?): Boolean = true
    /** Tutte le cartelle, anche a pezzi ([pezzo] riceve ogni volta tutto ciò che si è trovato); [vicino] = dove si apre. Fuori dal thread principale. */
    fun tutte(vicino: String?, basta: () -> Boolean, pezzo: (List<String>) -> Unit)
}

/**
 * il dialogo della cartella di Move, Copy, carica e scarica. Un tocco entra (⟵ risale) come
 * prima; la casella in cima cerca in tutte le cartelle e i risultati arrivano mentre si scrive (l'elenco di tutte si fa
 * all'apertura, il filtro è in memoria). Con [piu] (Move e Copy) tenere premuto sceglie più cartelle: il bottone diventa
 * «Move to 3 folders» e [piu] le riceve; se no il bottone dà a [uno] la cartella aperta.
 */
internal object SceltaCartelle {
    fun show(act: AppCompatActivity, albero: Albero, start: String?, okLabel: Int, piu: ((List<String>) -> Unit)?, uno: (String?) -> Unit) {
        val io = Executors.newSingleThreadExecutor()
        val chiuso = AtomicBoolean(false)
        var cur: String? = start
        var tutte: List<String> = emptyList()
        var finite = false
        val scelte = LinkedHashSet<String>()
        var righe: List<String?> = emptyList() // la chiave di ogni riga; null = «⟵ su» o riga vuota
        var giro = 0
        val visti = ArrayList<String>() // le cartelle viste sfogliando: si trovano anche se l'elenco di tutte non le ha

        val pad = act.dp(20)
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val cerca = EditText(act).apply {
            hint = act.getString(R.string.folders_search); setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0); compoundDrawablePadding = act.dp(10)
        }
        box.addView(cerca, LinearLayout.LayoutParams(-1, -2).apply { setMargins(pad, act.dp(4), pad, 0) })
        val nota = TextView(act).apply { setPadding(pad, act.dp(6), pad, act.dp(4)); setTextAppearance(R.style.TextAppearance_Viewer_Label_Small); setTextColor(androidx.core.content.ContextCompat.getColor(act, R.color.ink_muted)) }
        box.addView(nota, LinearLayout.LayoutParams(-1, -2))
        val lista = ListView(act)
        box.addView(lista, LinearLayout.LayoutParams(-1, act.dp(360)))

        lateinit var d: AlertDialog
        fun q() = cerca.text.toString().trim()

        fun bottone() {
            val b = d.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
            if (scelte.isNotEmpty()) {
                b.text = act.resources.getQuantityString(if (okLabel == R.string.copy_here) R.plurals.copy_to_n else R.plurals.move_to_n, scelte.size, scelte.size)
                b.isEnabled = true
            } else { b.setText(okLabel); b.isEnabled = q().isEmpty() && albero.scegliibile(cur) }
        }
        fun nota() {
            nota.text = when {
                scelte.isNotEmpty() -> act.getString(R.string.folders_chosen, scelte.joinToString(", ") { albero.nome(it) })
                piu != null -> act.getString(R.string.folders_hold)
                else -> ""
            }
            nota.visibility = if (nota.text.isEmpty()) View.GONE else View.VISIBLE
        }
        fun etichetta(k: String, conDove: Boolean): CharSequence = SpannableStringBuilder().apply {
            val on = k in scelte
            if (on) append("✓  ")
            val s = length; append(albero.nome(k)); if (on) setSpan(StyleSpan(Typeface.BOLD), s, length, 0)
            if (conDove) albero.dove(k).takeIf { it.isNotEmpty() }?.let { w -> append("\n"); val a = length; append(w); setSpan(RelativeSizeSpan(0.8f), a, length, 0) }
        }.let { t -> if (k in scelte) Icone.dentro(act, t, "✓", R.drawable.ic_check, androidx.core.content.ContextCompat.getColor(act, R.color.ink),
            act.resources.getDimensionPixelSize(R.dimen.text_body)) else t } // #sg06 onda 2: l'icona vera, non il glifo
        fun mostra(keys: List<String?>, labels: List<CharSequence>) {
            righe = keys
            val pos = lista.firstVisiblePosition
            lista.adapter = ArrayAdapter(act, android.R.layout.simple_list_item_1, labels)
            lista.setSelection(pos.coerceAtMost(labels.size - 1).coerceAtLeast(0))
        }
        fun risultati() {
            val hit = Cartelle.filtra(tutte, q())
            val keys = ArrayList<String?>(hit); val labels = ArrayList<CharSequence>(hit.map { etichetta(it, true) })
            if (hit.isEmpty()) { keys += null; labels += act.getString(if (finite) R.string.folders_none else R.string.folders_looking) }
            else if (!finite) { keys += null; labels += act.getString(R.string.folders_looking) }
            mostra(keys, labels)
            d.setTitle(R.string.folders_search_title)
        }
        lateinit var apri: (String?) -> Unit
        fun ridisegna() { if (q().isNotEmpty()) risultati() else apri(cur); nota(); bottone() }
        apri = { k ->
            cur = k
            val g = ++giro
            io.execute {
                val kids = try { albero.figli(k) } catch (_: Exception) { emptyList() }
                act.runOnUiThread {
                    if (chiuso.get()) return@runOnUiThread
                    kids.filter { it !in tutte }.let { n -> if (n.isNotEmpty()) { visti += n; tutte = tutte + n } }
                    if (g != giro || q().isNotEmpty()) return@runOnUiThread
                    val keys = ArrayList<String?>(); val labels = ArrayList<CharSequence>()
                    if (!albero.cima(k)) { keys += null; labels += "⟵ " + albero.nome(albero.su(k)) }
                    kids.forEach { keys += it; labels += etichetta(it, false) }
                    if (kids.isEmpty()) { keys += null; labels += act.getString(R.string.no_subfolders) }
                    mostra(keys, labels)
                    d.setTitle(albero.nome(k)); bottone()
                }
            }
        }
        fun tocca(pos: Int) {
            val k = righe.getOrNull(pos)
            if (k == null) { if (pos == 0 && q().isEmpty() && !albero.cima(cur)) apri(albero.su(cur)); return }
            if (q().isNotEmpty()) { cerca.setText(""); hideKeyboard(act, cerca) }
            apri(k); bottone()
        }
        fun tieni(pos: Int): Boolean {
            val k = righe.getOrNull(pos) ?: return false
            if (piu == null || !albero.scegliibile(k)) return false
            if (!scelte.remove(k)) scelte += k
            lista.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ridisegna(); return true
        }
        lista.setOnItemClickListener { _, _, pos, _ -> tocca(pos) }
        lista.setOnItemLongClickListener { _, _, pos, _ -> tieni(pos) }
        nota.setOnClickListener { if (scelte.isNotEmpty()) { scelte.clear(); ridisegna() } }
        cerca.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { ridisegna() }
        })

        d = MaterialAlertDialogBuilder(act, R.style.ThemeOverlay_Viewer_Dialog_List).setTitle(albero.nome(start)).setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(okLabel) { _, _ -> if (scelte.isNotEmpty()) piu?.invoke(scelte.toList()) else uno(cur) }
            .setOnDismissListener { chiuso.set(true); io.shutdown() }
            .show()
        nota(); apri(start)
        // l'elenco di tutte le cartelle, una volta, su un altro filo: la ricerca filtra in memoria
        Executors.newSingleThreadExecutor().execute {
            albero.tutte(start, { chiuso.get() }) { l -> act.runOnUiThread { if (!chiuso.get()) { tutte = (l + visti).distinct(); if (q().isNotEmpty()) risultati() } } }
            act.runOnUiThread { if (!chiuso.get()) { finite = true; if (q().isNotEmpty()) risultati() } }
        }
    }

    private fun hideKeyboard(act: AppCompatActivity, v: View) {
        (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
    }
}

/** Scegliere una cartella del TELEFONO (sposta, copia, scarica qui): si entra con un tocco, ⟵ risale, si cerca, si tiene premuto. */
object PhonePicker {
    fun show(act: AppCompatActivity, title: Int, okLabel: Int, start: File?, piu: ((List<File>) -> Unit)? = null, onPick: (File) -> Unit) {
        val roots = Storage.roots(act).map { it.absolutePath }
        fun nascosta(f: File, dir: File) = f.name.startsWith('.') ||
            (f.name == "Android" && roots.any { it == dir.absolutePath }) || Trashed.ghost(f)
        val albero = object : Albero {
            override fun figli(k: String?) = if (k == null) roots else File(k).let { dir ->
                dir.listFiles()?.filter { it.isDirectory && !nascosta(it, dir) }?.sortedBy { it.name.lowercase() }?.map { it.absolutePath } ?: emptyList() }
            override fun su(k: String?) = if (k == null || k in roots) null else File(k).parent
            override fun cima(k: String?) = k == null
            override fun nome(k: String?) = when {
                k == null -> act.getString(R.string.places_title)
                k == roots.firstOrNull() -> act.getString(R.string.internal_storage)
                k in roots -> act.getString(R.string.sd_card)
                else -> File(k).name
            }
            override fun dove(k: String) = PhoneOps.placeLabel(k)
            override fun scegliibile(k: String?) = k != null
            override fun tutte(vicino: String?, basta: () -> Boolean, pezzo: (List<String>) -> Unit) {
                val out = ArrayList<String>(); val pila = ArrayDeque(roots.map { File(it) })
                var ultimo = 0L
                while (pila.isNotEmpty() && !basta() && out.size < 20000) {
                    val dir = pila.removeFirst()
                    for (f in dir.listFiles() ?: continue) if (f.isDirectory && !nascosta(f, dir)) { out += f.absolutePath; pila.addLast(f) }
                    val ora = System.currentTimeMillis(); if (ora - ultimo > 200) { ultimo = ora; pezzo(out.toList()) }
                }
                pezzo(out.toList())
            }
        }
        @Suppress("DEPRECATION") val s = (start?.takeIf { it.isDirectory } ?: Environment.getExternalStorageDirectory()).absolutePath
        SceltaCartelle.show(act, albero, s, okLabel, piu?.let { p -> { l: List<String> -> p(l.map { File(it) }) } }) { k -> k?.let { onPick(File(it)) } }
    }
}

/** Scegliere una cartella del CLOUD (sposta, copia, carica qui): come [PhonePicker]; si parte dalla più profonda che c'è di [start]. */
object FolderPicker {
    fun show(act: AppCompatActivity, drive: CloudDrive, start: String, okLabel: Int = R.string.up_here, piu: ((List<String>) -> Unit)? = null, onPick: (String) -> Unit) {
        val albero = object : Albero {
            override fun figli(k: String?): List<String> {
                val p = k ?: ""
                val ref = drive.resolveDir(p, create = false) ?: return emptyList()
                return drive.list(ref, p).filter { it.isDir && !it.name.startsWith(".") }.map { it.path.trim('/') }
            }
            override fun su(k: String?) = (k ?: "").substringBeforeLast('/', "")
            override fun cima(k: String?) = k.isNullOrEmpty()
            override fun nome(k: String?) = k?.substringAfterLast('/')?.ifEmpty { null } ?: "Cloud"
            override fun dove(k: String) = k.substringBeforeLast('/', "").replace("/", " › ").ifEmpty { "Cloud" }
            // la cartella sopra quella aperta: le sorelle appena fatte si trovano anche se la lista del cloud è di prima
            override fun tutte(vicino: String?, basta: () -> Boolean, pezzo: (List<String>) -> Unit) =
                Cartelle.delCloud(act, drive, basta, vicino = (vicino ?: "").substringBeforeLast('/', ""), pezzo = pezzo)
        }
        Executors.newSingleThreadExecutor().execute {
            var p = start.trim('/')
            while (p.isNotEmpty() && (try { drive.resolveDir(p, false) } catch (_: Exception) { null }) == null) p = p.substringBeforeLast('/', "")
            act.runOnUiThread { if (!act.isDestroyed) SceltaCartelle.show(act, albero, p, okLabel, piu) { k -> onPick(k ?: "") } }
        }
    }
}
