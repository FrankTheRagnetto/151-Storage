package com.the151universe.storage

import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.the151universe.storage.MediaActivity.Companion.VIDEO_TENUTO_MAX
import com.the151universe.storage.MediaActivity.PageAdapter

// MediaActivity, il video dentro la pagina: il lettore del telefono, il ripiego media3, i comandi e lo schermo intero.

internal fun MediaActivity.kick(delay: Long = 0) { progress?.let { tick.removeCallbacks(it); tick.postDelayed(it, delay) } }

internal fun MediaActivity.fmt(ms: Int): String { val s = ms / 1000; return "${s / 60}:" + String.format(java.util.Locale.ROOT, "%02d", s % 60) }

internal fun MediaActivity.playInline(h: PageAdapter.VH, m: MediaItem) {
    if (m.cloud != null && m.cloud.path == scaricaDi) return // sta già scendendo: parte da solo appena arriva
    stopVideo()
    // il file sul telefono (o la copia del cloud già scaricata); un .avi va subito al ripiego media3
    val sorgente = m.cloud.let { cl -> if (cl == null) m.uri else CloudFiles.ready(this, cl)?.let { android.net.Uri.fromFile(it) } }
    // residuo un .avi del cloud su un telefono senza estrattore .avi non va in streaming: prima giù, poi media3
    if (sorgente == null && m.cloud != null && Ripiego.dalCloud(m.name, m.mime) { ProvaAvi.piattaformaApreAvi(this) } == Ripiego.Cloud.SCARICA_PRIMA) {
        scaricaPoiSuona(h, m, m.cloud); return
    }
    if (sorgente != null && Ripiego.primo(m.name, m.mime, sorgente.scheme) == Ripiego.Lettore.MEDIA3) { playMedia3(h, sorgente); return }
    val v = android.widget.VideoView(this)
    h.videoHost.removeAllViews()
    h.videoHost.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, android.view.Gravity.CENTER))   // alto quanto lo schermo: VideoView tiene le proporzioni (con WRAP_CONTENT un video verticale col telefono girato usciva allargato, giro 03/11)
    h.videoHost.isVisible = true
    h.play.isVisible = false
    h.spin.isVisible = true
    video = v; controls = h.controls
    val seek = h.controls.findViewById<android.widget.SeekBar>(R.id.pSeek)
    val time = h.controls.findViewById<TextView>(R.id.pTime)
    val dur = h.controls.findViewById<TextView>(R.id.pDur)
    val toggle = h.controls.findViewById<android.widget.ImageButton>(R.id.pToggle)
    val c = m.cloud
    val local = c?.let { CloudFiles.ready(this, it) }
    when {
        c == null -> v.setVideoURI(m.uri)
        local != null -> v.setVideoURI(android.net.Uri.fromFile(local))
        else -> Clouds.drive(this)?.streamUri(c)?.let { (u, hd) -> flusso = u; v.setVideoURI(android.net.Uri.parse(u), hd); tieniVideo(c) }
    }
    v.setOnPreparedListener { mp ->
        h.spin.isVisible = false
        h.image.isVisible = false
        seek.max = v.duration.coerceAtLeast(1)
        dur.text = fmt(v.duration)
        h.controls.isVisible = chrome
        v.start()
        segnaToggle(toggle, true)
        mp.setOnCompletionListener { fineVideo(toggle) }
        progress?.let { tick.removeCallbacks(it) }
        val r = object : Runnable { override fun run() { if (video === v) { seek.progress = v.currentPosition; time.text = fmt(v.currentPosition); if (playing) tick.postDelayed(this, 250) } } }
        progress = r
        playing = true
        tick.post(r)
    }
    v.setOnErrorListener { _, _, _ ->
        // il lettore del telefono non lo apre → una seconda prova con media3 (solo file sul telefono)
        if (sorgente != null && video === v && Ripiego.dopoErrore(sorgente.scheme) == Ripiego.Lettore.MEDIA3) {
            try { v.stopPlayback() } catch (_: Exception) {}
            h.videoHost.removeView(v); video = null; lasciaFlusso()
            playMedia3(h, sorgente)
            return@setOnErrorListener true
        }
        // residuo lo streaming di un .avi del cloud non parte → giù in cache e media3 (anche se la prova diceva sì)
        if (sorgente == null && c != null && video === v && Ripiego.dopoErroreCloud(m.name, m.mime) == Ripiego.Cloud.SCARICA_PRIMA) {
            try { v.stopPlayback() } catch (_: Exception) {}
            h.videoHost.removeView(v); video = null; lasciaFlusso()
            scaricaPoiSuona(h, m, c)
            return@setOnErrorListener true
        }
        videoNonVa(h, m); true }
    toccoSulVideo(h)
    toggle.setOnClickListener { if (v.isPlaying) { v.pause(); playing = false; segnaToggle(toggle, false) } else { v.start(); playing = true; kick(); segnaToggle(toggle, true) } }
    h.controls.findViewById<View>(R.id.pBack).setOnClickListener { v.seekTo((v.currentPosition - 10_000).coerceAtLeast(0)); if (!playing) kick(250) }
    h.controls.findViewById<View>(R.id.pFwd).setOnClickListener { v.seekTo((v.currentPosition + 10_000).coerceAtMost(v.duration)); if (!playing) kick(250) }
    h.controls.findViewById<View>(R.id.pFull).setOnClickListener { fullscreen(!full) }
    seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: android.widget.SeekBar, p: Int, user: Boolean) { if (user) { v.seekTo(p); time.text = fmt(p) } }
        override fun onStartTrackingTouch(s: android.widget.SeekBar) {}
        override fun onStopTrackingTouch(s: android.widget.SeekBar) {}
    })
}

/**
 * #cl12 lotto D (telefono di prova: VID-20251025-WA0005.mp4 dalla ricerca — rotella 8,6 s, poi solo il ▶ e nessuna barra, «come una
 * foto»): non era la durata di un video corto. Il cloud rispondeva «Not found» (il file non c'è più dove la lista lo
 * crede), il lettore dava errore e [stopVideo] ridisegnava la pagina: l'errore spariva e tornava il ▶ di un video
 * che non può partire. Ora l'errore resta (anche ridisegnando), e se il cloud dice che il file non c'è più lo dice.
 */
internal fun MediaActivity.videoNonVa(h: PageAdapter.VH, m: MediaItem) {
    val key = m.uri.toString()
    videoRotti[key] = R.string.media_video_error
    h.spin.isVisible = false; h.play.isVisible = false; h.error.isVisible = true; h.error.setText(R.string.media_video_error)
    stopVideo()
    val c = m.cloud ?: return
    val drive = Clouds.drive(this) ?: return
    io.lavora {
        val via = drive.knowsInfo && try { drive.info(realEntry(c).ref) == null } catch (_: Exception) { false }
        if (via) runOnUiThread {
            if (isDestroyed || videoRotti[key] == null) return@runOnUiThread
            videoRotti[key] = R.string.media_video_gone
            pageHolder(pager.currentItem)?.takeIf { it.item === m }?.let { p -> p.error.isVisible = true; p.error.setText(R.string.media_video_gone) }
        }
    }
}
internal fun MediaActivity.lasciaFlusso() { flusso?.let { LocalStream.rilascia(it) }; flusso = null }

/**
 * Residuo un .avi del cloud che il lettore del telefono non sa aprire (non Samsung). Invece dello streaming si
 * porta giù nella cache dei file del cloud ([CloudFiles.fetch]: `.part`, dimensione controllata, rinomina; mai sopra un
 * file del cloud) con la rotella della pagina, poi lo suona il ripiego media3 sul file locale. Si cambia pagina → il
 * download si ferma (e il `.part` sparisce); la copia arrivata resta in cache e la volta dopo parte subito.
 */
internal fun MediaActivity.scaricaPoiSuona(h: PageAdapter.VH, m: MediaItem, c: CloudEntry) {
    val drive = Clouds.drive(this) ?: return
    h.play.isVisible = false; h.error.isVisible = false; h.spin.isVisible = true
    scaricaDi = c.path
    if (!scaricando.add(c.path)) return // il filo di prima è ancora vivo: continua lui
    io.lavora {
        var fermato = false
        val f = try {
            CloudFiles.fetch(this, drive, c) { if (scaricaDi != c.path) throw java.io.InterruptedIOException("left the page") }
        } catch (_: java.io.InterruptedIOException) { fermato = true; null
        } catch (e: Exception) {
            runOnUiThread {
                if (scaricaDi != c.path || isDestroyed) return@runOnUiThread
                scaricaDi = null
                pageHolder(pager.currentItem)?.takeIf { it.item === m }?.let { p -> p.spin.isVisible = false; p.error.isVisible = true; p.error.setText(R.string.media_video_error) }
                Ask.toast(this, getString(R.string.cloud_open_failed, Parole.vista(e)))
            }
            null
        } finally { scaricando.remove(c.path) }
        // arrivato, o fermato proprio mentre la pagina tornava su di lui: in tutti e due i casi si riparte da playInline
        if (f != null || (fermato && scaricaDi == c.path)) runOnUiThread {
            if (scaricaDi != c.path || isDestroyed) return@runOnUiThread
            scaricaDi = null
            val p = pageHolder(pager.currentItem)?.takeIf { it.item === m } ?: return@runOnUiThread
            playInline(p, m) // c'è la copia sul telefono: Ripiego la manda a media3 (fermato: un download nuovo)
        }
    }
}

/**
 * lo stesso video dentro la pagina, ma col lettore di ripiego ([LettoreMedia3]): stessi comandi, stessi gesti.
 * Lo sceglie [Ripiego] (un .avi, o il lettore del telefono che ha detto errore); mai per lo streaming del cloud.
 */
internal fun MediaActivity.playMedia3(h: PageAdapter.VH, sorgente: Uri) {
    h.videoHost.removeAllViews()
    h.videoHost.isVisible = true
    h.play.isVisible = false
    h.spin.isVisible = true
    controls = h.controls
    val seek = h.controls.findViewById<android.widget.SeekBar>(R.id.pSeek)
    val time = h.controls.findViewById<TextView>(R.id.pTime)
    val dur = h.controls.findViewById<TextView>(R.id.pDur)
    val toggle = h.controls.findViewById<android.widget.ImageButton>(R.id.pToggle)
    lateinit var l: LettoreMedia3
    l = LettoreMedia3(this, h.videoHost, sorgente, object : LettoreMedia3.Ascolta {
        override fun pronto(durataMs: Long) {
            if (exo !== l || isDestroyed) return
            h.spin.isVisible = false
            h.image.isVisible = false
            seek.max = durataMs.toInt().coerceAtLeast(1)
            dur.text = fmt(durataMs.toInt())
            h.controls.isVisible = chrome
            l.suona()
            segnaToggle(toggle, true)
            progress?.let { tick.removeCallbacks(it) }
            val r = object : Runnable { override fun run() { if (exo === l) { val p = l.posizioneMs.toInt(); seek.progress = p; time.text = fmt(p); if (playing) tick.postDelayed(this, 250) } } }
            progress = r
            playing = true
            tick.post(r)
        }
        override fun finito() { if (exo !== l) return; fineVideo(toggle) }
        override fun errore(codice: String) {
            if (exo !== l) return
            android.util.Log.w("MediaActivity", "media3: $codice")
            h.item?.let { videoNonVa(h, it) } ?: run { h.spin.isVisible = false; h.error.isVisible = true; h.error.setText(R.string.media_video_error); stopVideo() }
        }
    })
    exo = l
    toccoSulVideo(h)
    toggle.setOnClickListener { if (l.inCorso) { l.pausa(); playing = false; segnaToggle(toggle, false) } else { l.suona(); playing = true; kick(); segnaToggle(toggle, true) } }
    h.controls.findViewById<View>(R.id.pBack).setOnClickListener { l.vaiA((l.posizioneMs - 10_000).coerceAtLeast(0)); if (!playing) kick(250) }
    h.controls.findViewById<View>(R.id.pFwd).setOnClickListener { l.vaiA((l.posizioneMs + 10_000).coerceAtMost(l.durataMs)); if (!playing) kick(250) }
    h.controls.findViewById<View>(R.id.pFull).setOnClickListener { fullscreen(!full) }
    seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: android.widget.SeekBar, p: Int, user: Boolean) { if (user) { l.vaiA(p.toLong()); time.text = fmt(p) } }
        override fun onStartTrackingTouch(s: android.widget.SeekBar) {}
        override fun onStopTrackingTouch(s: android.widget.SeekBar) {}
    })
}

/**
 * l'icona e la parola dicono la STESSA cosa, il gesto che il
 * tocco farà: fermo = ▶ «Play», va = ❚❚ «Pause».
 */
internal fun MediaActivity.segnaToggle(toggle: android.widget.ImageButton, vaAdesso: Boolean) {
    toggle.setImageResource(if (vaAdesso) R.drawable.ic_pause else R.drawable.ic_play)
    toggle.contentDescription = getString(if (vaAdesso) R.string.v_pause else R.string.v_play)
}

/** #cl12 fine del video: fermo sull'ultimo fotogramma CON i comandi e la barra in vista (prima restava il nero, senza niente). */
internal fun MediaActivity.fineVideo(toggle: android.widget.ImageButton) {
    segnaToggle(toggle, false); playing = false; kick()
    if (!chrome) toggleChrome() else controls?.let { it.isVisible = true; it.alpha = 1f }
}

/**
 * #cl12 un tocco OVUNQUE sulla pagina del video (anche sul nero intorno, fuori dal riquadro del video) mostra o nasconde
 * comandi e barre. Prima ascoltava solo il riquadro del video (VideoView si fa grande quanto il video), e sul nero
 * il tocco non faceva niente: dopo ▶ i comandi non tornavano più.
 */
internal fun MediaActivity.toccoSulVideo(h: PageAdapter.VH) {
    h.videoHost.isClickable = true
    h.videoHost.setOnClickListener { toggleChrome() }
}

/** Schermo intero: il telefono si gira col video e le barre spariscono. */
internal fun MediaActivity.fullscreen(on: Boolean) {
    full = on
    requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    if (on == chrome) toggleChrome()
}

/**
 * il video del cloud che parte in streaming scende
 * anche nella cache del telefono, dietro; tornandoci si apre dal file ([CloudFiles.ready] in [playInline]), subito.
 * Fino a [VIDEO_TENUTO_MAX]: oltre resta solo lo streaming. La cache la svuota Android quando serve spazio.
 */
internal fun MediaActivity.tieniVideo(c: CloudEntry) {
    if (c.size !in 0..VIDEO_TENUTO_MAX) return
    val drive = Clouds.drive(this) ?: return
    try { tenuti.lavora { try { CloudFiles.fetch(this, drive, c) } catch (_: Exception) {} } } catch (_: Exception) {}
}

internal fun MediaActivity.stopVideo() {
    scaricaDi = null // un download del visore in corso si ferma (residuo #f89k)
    playing = false; progress?.let { tick.removeCallbacks(it) }; progress = null
    val v = video
    val l = exo
    if (v == null && l == null) return
    if (v != null) {
        try { v.stopPlayback() } catch (_: Exception) {}
        (v.parent as? ViewGroup)?.let { host -> host.removeView(v); host.visibility = View.GONE }
    }
    lasciaFlusso() // il lettore ha smesso di chiedere → le corsie del video non restano appese in memoria
    if (l != null) { val host = l.scena.parent as? ViewGroup; l.chiudi(); host?.visibility = View.GONE } // il ripiego
    controls?.isVisible = false
    video = null; exo = null; controls = null
    if (full) fullscreen(false)
    val i = pager.currentItem
    pager.post { if (!isDestroyed) pager.adapter?.notifyItemChanged(i) }
}
