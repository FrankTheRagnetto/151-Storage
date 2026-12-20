package com.the151universe.storage

import android.content.Intent
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.util.Locale

// MainActivity, il posto Documenti: la libreria (filtra, conta, ordina), la selezione dei documenti e i recenti.

/** la data di un file di Docs = LA legge della data, la stessa di Media e Phone (mai il solo orologio). */
internal fun MainActivity.dataDoc(f: LibFile): Long = Gallery.dataLegge(f.path, f.name, f.mtime)

/** Filtra, conta e ordina FUORI dal thread principale; l'ultimo giro vince. */
internal fun MainActivity.renderLibrary(scrollTop: Boolean = false, enter: Int? = null) {
    if (!Storage.hasAccess(this)) return
    val all = Library.files
    val c = cat
    val s = sort
    val q = query.lowercase(Locale.ROOT)
    val hid = SettingsActivity.hiddenDocs(this) // tipi nascosti nelle Impostazioni: via anche da All
    val gen = ++filterGen
    if (filterExec.isShutdown) return
    filterExec.lavora {
        val counts = IntArray(Cat.entries.size)
        val out = ArrayList<LibFile>()
        for (f in all) {
            if (q.isNotEmpty() && !f.nameKey.contains(q)) continue
            if (f.cat.name in hid) continue
            // «All» = la somma delle linguette (l'audio compreso), la regola di core [Cat.tiene]
            counts[f.cat.ordinal]++
            counts[Cat.ALL.ordinal]++
            if (c.tiene(f.cat)) out += f
        }
        // la data dei documenti = LA legge (nome > cartella > orologio: un documento non ha data «dentro»), la
        // stessa che la riga mostra ([dataDoc]); una volta per file, non a ogni confronto
        val data = if (s == Order.SIZE || s == Order.TYPE) null else HashMap<LibFile, Long>(out.size * 2).apply { for (f in out) put(f, dataDoc(f)) }
        out.sortWith(Livelli.confronto<LibFile>(s, compareBy { it.nameKey }, { data!!.getValue(it) }, { it.size }, { it.ext },
            aZ = compareBy<LibFile> { it.nameKey }.thenByDescending { data!!.getValue(it) }))
        main.post {
            if (gen != filterGen || isDestroyed) return@post
            // le linguette vuote non si vedono («zero Word, zero Excel… why am I even seeing those?»);
            // restano «All» e quella aperta. Mentre si cerca contano i risultati: si nasconde anche lì quello che è vuoto
            for ((k, chip) in chipOf) { chip.text = tabLabel(k, counts[k.ordinal]); chip.isVisible = k == Cat.ALL || (k.name !in hid && (k == c || counts[k.ordinal] > 0)) }
            adapter.submit(out)
            if (scrollTop) libList.scrollToPosition(0)
            if (enter != null) Motion.slideIn(libList, enter)
            val scanning = Library.scanning
            if (!scanning) libPull.isRefreshing = false
            libEmpty.isVisible = out.isEmpty()
            when {
                out.isNotEmpty() -> {}
                // prima della prima lettura «No files of this kind» lampeggiava all'apertura (niente salti)
                all.isEmpty() && (scanning || !Library.loadedFromCache) -> libEmpty.mostra(getString(R.string.lib_scanning))
                // #sg06 onda 2: ogni vuoto ha la sua via d'uscita
                q.isNotEmpty() -> libEmpty.mostra(getString(R.string.search_none_title), getString(R.string.lib_no_match), R.drawable.ic_search,
                    getString(R.string.search_clear)) { svuotaRicerca() }
                else -> libEmpty.mostra(getString(R.string.lib_nothing), null, R.drawable.ic_documents,
                    getString(R.string.sort_show_all).takeIf { c != Cat.ALL }) { chipOf[Cat.ALL]?.isChecked = true }
            }
            val n = out.size
            libStatus.text = buildString {
                append(if (n == 1) "1 file" else String.format(Locale.UK, "%,d files", n))
                if (scanning) append(" · ").append(getString(R.string.lib_updating))
            }
        }
    }
}

internal fun MainActivity.openFile(f: LibFile) {
    val uri = try { Storage.uriFor(this, f.path) } catch (e: Exception) {
        Toast.makeText(this, R.string.error_open, Toast.LENGTH_LONG).show(); return
    }
    open(uri, path = f.path)
}

// ---------------------------------------------------------------- selezione

internal fun MainActivity.toggle(f: LibFile) {
    if (selected.remove(f.path) == null) selected[f.path] = f
    docsSelectionChanged()
}

/** Casella tenuta premuta: se sono già tutti scelti li toglie, altrimenti sceglie tutti quelli in vista. */
internal fun MainActivity.toggleAll() {
    val visible = adapter.visible()
    if (visible.isNotEmpty() && visible.all { selected.containsKey(it.path) }) selected.clear()
    else for (f in visible) selected[f.path] = f
    docsSelectionChanged()
}

internal fun MainActivity.clearSelection() {
    if (!selecting) return
    selected.clear()
    docsSelectionChanged()
}

internal fun MainActivity.docsSelectionChanged() {
    val on = selecting
    backSelection.isEnabled = on
    backPlace.isEnabled = !on
    val files = selected.values.map { java.io.File(it.path) }
    val acts = if (!on) emptyList() else listOf(
        SelAction(R.string.sel_delete, R.drawable.ic_delete) { deleter.startMany(selected.values.toList()) },
        SelAction(R.string.sel_share, R.drawable.ic_share) { shareUris(files.mapNotNull { f -> try { Storage.uriFor(this, f.path) to Thumbs.mimeOf(f.name) } catch (_: Exception) { null } }) },
        SelAction(R.string.sel_upload, R.drawable.ic_upload) {
            uploadSheet(selected.values.map { UpSource(it.path, it.name, it.size, Thumbs.mimeOf(it.name), 0, it.mtime, it.path) }) { clearSelection() }
        },
    ) + phoneSecondary(files) { clearSelection(); Library.refresh(this, force = true) }
    renderSelBar(selected.size, acts) { clearSelection() }
    if (on && !prefs.getBoolean("selHint", false)) {
        prefs.edit().putBoolean("selHint", true).apply()
        Snackbar.make(root, R.string.select_hint, Snackbar.LENGTH_LONG).show()
    }
    if (!on) { fab.show(); showTab() }
    @Suppress("NotifyDataSetChanged") adapter.notifyDataSetChanged()
}

internal fun MainActivity.badgeText(f: LibFile): String = when {
    f.ext.isEmpty() -> "?"
    f.ext == "jpeg" -> "JPG"
    f.ext == "markdown" -> "MD"
    else -> f.ext.take(4).uppercase(Locale.ROOT)
}

// ---------------------------------------------------------------- recenti

/**
 * Apre un URI nel visualizzatore. v1 crashava qui (SecurityException da startActivity) quando
 * si toccava un recente arrivato da "Apri con": il permesso temporaneo era gia' morto e il flag
 * FLAG_GRANT_READ_URI_PERMISSION chiedeva di ri-concedere un permesso che non avevamo piu'.
 * Ora il flag si mette solo se il permesso c'e' davvero, e ogni errore diventa un messaggio.
 */
internal fun MainActivity.open(uri: Uri, fromRecents: Boolean = false, path: String? = null) {
    val i = Intent(this, ViewerActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
        .putExtra(ViewerActivity.EXTRA_FROM_MAIN, true).putExtra(ViewerActivity.EXTRA_GETTONE, ViewerActivity.GETTONE)
    if (path != null) i.putExtra(ViewerActivity.EXTRA_PATH, path)
    if (Recents.canRead(this, uri)) i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    else if (fromRecents) {
        Recents.remove(this, uri.toString())
        render()
        Toast.makeText(this, R.string.recent_gone, Toast.LENGTH_LONG).show()
        return
    }
    try {
        startActivity(i)
    } catch (e: Exception) {
        android.util.Log.w("151Viewer", "apertura fallita: $uri", e)
        if (fromRecents) { Recents.remove(this, uri.toString()); render() }
        Toast.makeText(this, if (e is SecurityException) R.string.recent_gone else R.string.error_open, Toast.LENGTH_LONG).show()
    }
}

internal fun MainActivity.render() {
    Recents.prune(this) // via le voci senza permesso (es. arrivate da "Apri con" con la v1)
    val items = Recents.list(this)
    list.removeAllViews()
    if (list.dividerDrawable == null) {
        list.dividerDrawable = InsetDrawable(ContextCompat.getDrawable(this, R.drawable.seam_line), dp(70), 0, 0, 0)
        list.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }
    list.isVisible = items.isNotEmpty()
    empty.isVisible = !tabDocs && items.isEmpty()
    val now = System.currentTimeMillis()
    for (r in items) {
        val row = layoutInflater.inflate(R.layout.item_recent, list, false)
        Sections.paintBadge(row.findViewById(R.id.badge), Sections.catOfName(r.name), Sections.badgeText(r.name), resources.getDimension(R.dimen.radius_cut))
        row.findViewById<TextView>(R.id.name).text = r.name
        val meta = mutableListOf<String>()
        if (r.size >= 0) meta += Sizes.short(r.size)
        if (r.kind == Kind.PDF.name && r.page > 1) meta += "pag. ${r.page}"
        meta += Dates.ago(r.time, now)
        row.findViewById<TextView>(R.id.meta).text = meta.joinToString(" · ")
        row.setOnClickListener { open(Uri.parse(r.uri), fromRecents = true, path = Storage.ownPath(this, Uri.parse(r.uri))) }
        row.setOnLongClickListener {
            MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Viewer_Dialog_List)
                .setTitle(r.name)
                .setItems(arrayOf(getString(R.string.remove_from_recents))) { _, _ ->
                    Recents.remove(this, r.uri); render()
                }
                .show()
            true
        }
        list.addView(row)
    }
}

internal fun MainActivity.hideKeyboard() {
    if (libSearch.hasFocus()) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(libSearch.windowToken, 0)
        libSearch.clearFocus()
    }
}
