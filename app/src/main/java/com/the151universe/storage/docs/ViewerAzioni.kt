package com.the151universe.storage

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import org.json.JSONObject
import kotlin.math.max
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.the151universe.storage.ViewerActivity.Companion.TAG

// ViewerActivity, le azioni del menu: condividi, apri con, link esterni, vai a pagina, password, info; e la ricerca nel testo.

internal fun ViewerActivity.share() {
    val i = info ?: return
    val send = Intent(Intent.ACTION_SEND)
    if (i.uri != null) {
        send.type = i.mime
        send.putExtra(Intent.EXTRA_STREAM, i.uri)
        send.clipData = ClipData.newRawUri(i.name, i.uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } else {
        send.type = "text/plain"
        send.putExtra(Intent.EXTRA_TEXT, i.sharedText)
    }
    startChooser(send, getString(R.string.share))
}

internal fun ViewerActivity.openWithOther() {
    val i = info ?: return
    val uri = i.uri ?: return
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, i.mime.takeIf { it.isNotBlank() } ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startChooser(view, getString(R.string.open_with))
}

/** Chooser che esclude 151 Viewer stesso (altrimenti "Apri con" riaprirebbe noi). */
internal fun ViewerActivity.startChooser(target: Intent, title: String) {
    val chooser = Intent.createChooser(target, title)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewerActivity::class.java)))
    try {
        startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        // es. file:// verso altre app (FileUriExposedException)
        Log.w(TAG, "chooser fallito", e)
        Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
    }
}

internal fun ViewerActivity.confirmExternalLink(u: Uri) {
    MaterialAlertDialogBuilder(this)
        .setTitle("Open the link?")
        .setMessage(u.toString())
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton("Open") { _, _ ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        }
        .show()
}

internal fun ViewerActivity.gotoDialog() {
    if (pdfPages < 1) return
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        hint = "$pdfPage"
        setSelectAllOnFocus(true)
        imeOptions = EditorInfo.IME_ACTION_GO
    }
    val box = FrameLayout(this).apply {
        setPadding(dp(24), dp(8), dp(24), 0)
        addView(input)
    }
    val dlg = MaterialAlertDialogBuilder(this)
        .setTitle(getString(R.string.page_of, pdfPages))
        .setView(box)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.go) { _, _ -> goPage(input.text.toString()) }
        .create()
    input.setOnEditorActionListener { _, a, _ ->
        if (a == EditorInfo.IME_ACTION_GO) { goPage(input.text.toString()); dlg.dismiss(); true } else false
    }
    dlg.setOnShowListener {
        input.requestFocus()
        WindowCompat.getInsetsController(dlg.window!!, input).show(WindowInsetsCompat.Type.ime())
    }
    dlg.show()
}

internal fun ViewerActivity.goPage(s: String) {
    val n = s.trim().toIntOrNull() ?: return
    js("V.goto(${n.coerceIn(1, max(1, pdfPages))})")
}

internal fun ViewerActivity.passwordDialog(wrong: Boolean) {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        hint = getString(R.string.password_hint)
    }
    val box = FrameLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(input) }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.password_title)
        .setMessage(if (wrong) getString(R.string.password_wrong) else null)
        .setView(box)
        .setCancelable(false)
        .setNegativeButton(R.string.cancel) { _, _ -> js("V.passwordCancel()") }
        .setPositiveButton(R.string.ok) { _, _ -> js("V.password(${JSONObject.quote(input.text.toString())})") }
        .show()
}

internal fun ViewerActivity.infoDialog() {
    val i = info ?: return
    val lines = mutableListOf("Name: ${i.name}", "Type: ${i.mime}")
    if (i.size >= 0) lines += "Size: ${Sizes.short(i.size)} (${i.size} bytes)"
    if (i.kind == Kind.PDF && pdfPages > 0) lines += "Pages: $pdfPages"
    i.uri?.let { lines += "Origine: ${it.scheme}://${it.authority ?: ""}" }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.file_info)
        .setMessage(lines.joinToString("\n"))
        .setPositiveButton(R.string.ok, null)
        .show()
}

// ---------------------------------------------------------------- ricerca

internal fun ViewerActivity.setupSearch() {
    searchInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            main.removeCallbacks(runFind)
            main.postDelayed(runFind, 300)
        }
    })
    searchInput.setOnEditorActionListener { _, action, ev ->
        if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
            main.removeCallbacks(runFind)
            find(again = true, prev = false)
            true
        } else false
    }
    findViewById<ImageButton>(R.id.searchNext).setOnClickListener { find(again = true, prev = false) }
    findViewById<ImageButton>(R.id.searchPrev).setOnClickListener { find(again = true, prev = true) }
    findViewById<ImageButton>(R.id.searchClose).setOnClickListener { closeSearch() }
}

internal fun ViewerActivity.find(again: Boolean, prev: Boolean) {
    val q = searchInput.text.toString()
    val w = web ?: return
    if (q.isEmpty()) {
        searchCount.text = ""
        if (info?.kind == Kind.PDF) js("V.findClose()") else w.clearMatches()
        lastQuery = ""
        return
    }
    val isAgain = again && q == lastQuery
    lastQuery = q
    if (info?.kind == Kind.PDF) {
        js("V.find(${JSONObject.quote(q)}, $prev, $isAgain)")
    } else {
        if (isAgain) w.findNext(!prev) else w.findAllAsync(q)
    }
}

internal fun ViewerActivity.findLabel(current: Int, total: Int): String =
    if (total <= 0) "No matches" else "$current of $total"

internal fun ViewerActivity.openSearch() {
    searchBar.isVisible = true
    searchInput.requestFocus()
    searchInput.selectAll()
    WindowCompat.getInsetsController(window, searchInput).show(WindowInsetsCompat.Type.ime())
}

internal fun ViewerActivity.closeSearch() {
    searchBar.isVisible = false
    main.removeCallbacks(runFind)
    WindowCompat.getInsetsController(window, searchInput).hide(WindowInsetsCompat.Type.ime())
    searchCount.text = ""
    lastQuery = ""
    if (info?.kind == Kind.PDF) js("V.findClose()") else web?.clearMatches()
}
