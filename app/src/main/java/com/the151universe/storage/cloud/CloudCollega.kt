package com.the151universe.storage

import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Il Cloud, «collegare»: il foglietto per collegare WebDAV/SFTP/WebDAV o Proton Drive, l'account, scollegarsi.
// Pezzi di [CloudPane] (lo stato resta là).
// ------------------------------------------------------------ collegare

internal fun CloudPane.slipMode(title: Int, body: CharSequence, errata: Boolean) {
    browse.isVisible = false
    slipScroll.isVisible = true
    slip.background = ContextCompat.getDrawable(act, if (errata) R.drawable.slip_errata else R.drawable.slip)
    // errata (DESIGN.md, Errata Slip): il bollino diventa vermiglio con l'icona d'acetato
    (slipBadge.background as? android.graphics.drawable.GradientDrawable)?.setColor(ContextCompat.getColor(act, if (errata) R.color.vermilion else R.color.place_cloud))
    slipIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (errata) ContextCompat.getColor(act, R.color.acetate) else Sections.onHue(act, boardColor()))
    val acc = Clouds.account(act)
    slipAddress.isVisible = errata && acc != null && acc.url.isNotEmpty()
    slipAddress.text = acc?.url?.removePrefix("https://")?.removePrefix("http://").orEmpty()
    slipTitle.setText(title)
    slipBody.text = body
    choices.isVisible = false
    form.isVisible = false
    primary.isVisible = false
    secondary.isVisible = false
    primary.isEnabled = true
}

internal fun CloudPane.showConnect() {
    slipMode(R.string.cloud_connect_title, act.getString(R.string.cloud_connect_body), false)
    choices.isVisible = true
    act.placeChromeChanged()
}

internal fun CloudPane.showForm(error: String? = null) {
    slipMode(if (error != null) R.string.cloud_failed_title else R.string.cloud_connect_title, error ?: act.getString(R.string.cloud_connect_body), error != null)
    form.isVisible = true
    primary.isVisible = true
    primary.setText(if (error != null) R.string.cloud_retry else R.string.cloud_connect)
    primary.setOnClickListener { tryConnect() }
    secondary.isVisible = true
    secondary.setText(R.string.cloud_back)
    secondary.setOnClickListener { showConnect() }
}

internal fun CloudPane.tryConnect() {
    var url = urlIn.text.toString().trim()
    val user = userIn.text.toString().trim()
    val pass = passIn.text.toString()
    if (url.isEmpty() || user.isEmpty() || pass.isEmpty()) { Toast.makeText(act, R.string.cloud_fill_all, Toast.LENGTH_LONG).show(); return }
    if (!url.contains("://")) url = "https://$url"
    if (!url.startsWith("https://") && !isLocalTest(url)) { showForm(act.getString(R.string.cloud_need_https)); return }
    primary.isEnabled = false
    primary.setText(R.string.cloud_trying)
    io.lavora {
        val err = WebDav(url, user, pass, "").check()
        act.runOnUiThread {
            if (act.isDestroyed) return@runOnUiThread
            if (err != null) { showForm(err); return@runOnUiThread }
            Clouds.saveWebDav(act, url, user, pass)
            Uploads.forgetUploaded(act) // un cloud nuovo: i segni «nel cloud» di prima non valgono
            Offline.forget(act)
            passIn.setText("")
            stack.clear(); cache.clear()
            renderState()
        }
    }
}

/** Solo per le prove sull'emulatore (10.0.2.2 = il PC): la build di debug lo permette in chiaro. */
internal fun CloudPane.isLocalTest(url: String) = url.startsWith("http://10.0.2.2")

internal fun CloudPane.connectProton() {
    Clouds.saveProton(act)
    Uploads.forgetUploaded(act)
    renderState()
}

internal fun CloudPane.showProton() {
    slipMode(R.string.proton_title, act.getString(R.string.proton_body), false)
    primary.isVisible = true
    primary.setText(R.string.proton_open)
    primary.setOnClickListener { act.openFromProton() }
    secondary.isVisible = true
    secondary.setText(R.string.cloud_disconnect)
    secondary.setOnClickListener { disconnect() }
    if (!protonInstalled()) slipBody.text = act.getString(R.string.proton_body) + "\n\n" + act.getString(R.string.proton_missing)
}


internal fun CloudPane.account() {
    val a = Clouds.account(act) ?: return
    MaterialAlertDialogBuilder(act).setTitle(R.string.cloud_account)
        .setMessage(if (a.kind == Clouds.KIND_PROTON) a.label else "${a.label}\n${a.url}")
        .setPositiveButton(R.string.ok, null).show()
}

internal fun CloudPane.disconnect() {
    MaterialAlertDialogBuilder(act).setTitle(R.string.cloud_disconnect).setMessage(R.string.cloud_disconnect_body)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.cloud_disconnect) { _, _ ->
            Clouds.forget(act); Uploads.forgetUploaded(act); Offline.forget(act); DirCache.forget(act); stack.clear(); cache.clear(); renderState()
        }.show()
}
