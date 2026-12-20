package com.the151universe.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.image.ImageOutput
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput

/**
 * il lettore di ripiego (media3/ExoPlayer) per i video che il lettore del telefono non apre — gli .avi fuori dai
 * Samsung. Lo sceglie [Ripiego]; i comandi (tempo, barra, −10/+10, schermo intero) restano quelli del visore.
 * Solo file sul telefono ([SoloSulTelefono]): niente rete. I fotogrammi MJPEG (le vecchie fotocamere) diventano
 * foto JPEG e li disegna Android ([Mjpeg]): nessun telefono ha un decoder MJPEG di sistema garantito.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class LettoreMedia3(ctx: Context, private val host: FrameLayout, sorgente: Uri, private val ascolta: Ascolta) {
    interface Ascolta {
        fun pronto(durataMs: Long)
        fun finito()
        fun errore(codice: String)
    }

    /** Tela (video vero) e foto (fotogrammi MJPEG) nella stessa scena; la scena tiene acceso lo schermo mentre suona. */
    val scena = FrameLayout(ctx)
    private val tela = TextureView(ctx)
    private val foto = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    val player: ExoPlayer = ExoPlayer.Builder(ctx, ProgressiveMediaSource.Factory(SoloSulTelefono.Factory(ctx), Mjpeg.Estrattori()))
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build()
    private var chiuso = false
    private var avviato = false
    private var proporzione = 0f
    private val adatta = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) host.post { adattaTela() } }

    init {
        scena.addView(tela, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        scena.addView(foto, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(scena, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addOnLayoutChangeListener(adatta)
        player.setVideoTextureView(tela)
        player.setImageOutput(object : ImageOutput {
            override fun onImageAvailable(presentationTimeUs: Long, bitmap: Bitmap) {
                foto.post { if (!chiuso) { foto.setImageBitmap(bitmap); if (foto.visibility != View.VISIBLE) { foto.visibility = View.VISIBLE; tela.visibility = View.GONE } } }
            }
            override fun onDisabled() {}
        })
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(v: VideoSize) {
                if (v.width > 0 && v.height > 0) { proporzione = v.width * v.pixelWidthHeightRatio / v.height; adattaTela() }
            }
            override fun onPlaybackStateChanged(s: Int) {
                if (chiuso) return
                if (s == Player.STATE_READY && !avviato) { avviato = true; ascolta.pronto(player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L) }
                if (s == Player.STATE_ENDED) ascolta.finito()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { scena.keepScreenOn = isPlaying }
            override fun onPlayerError(e: PlaybackException) { if (!chiuso) ascolta.errore(e.errorCodeName) }
        })
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(sorgente))
        player.prepare()
    }

    /** La tela con le proporzioni del video, al centro (come fa VideoView): si rifà quando il telefono gira. */
    private fun adattaTela() {
        if (chiuso || proporzione <= 0f || host.width == 0 || host.height == 0) return
        val w = host.width; val h = host.height
        val (tw, th) = if (w.toFloat() / h > proporzione) Pair((h * proporzione).toInt(), h) else Pair(w, (w / proporzione).toInt())
        val lp = tela.layoutParams as FrameLayout.LayoutParams
        if (lp.width != tw || lp.height != th) tela.layoutParams = FrameLayout.LayoutParams(tw, th, Gravity.CENTER)
    }

    val inCorso get() = player.isPlaying
    val posizioneMs get() = player.currentPosition
    val durataMs get() = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
    fun pausa() = player.pause()
    fun suona() { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }
    fun vaiA(ms: Long) = player.seekTo(ms)

    fun chiudi() {
        if (chiuso) return
        chiuso = true
        host.removeOnLayoutChangeListener(adatta)
        try { player.release() } catch (_: Exception) {}
        host.removeView(scena)
    }
}

/** Solo file del telefono (file://, content://): il lettore di ripiego non apre mai una connessione. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class SoloSulTelefono(ctx: Context) : DataSource {
    class Factory(private val ctx: Context) : DataSource.Factory { override fun createDataSource(): DataSource = SoloSulTelefono(ctx) }

    private val file = FileDataSource()
    private val content = ContentDataSource(ctx)
    private var aperta: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) { file.addTransferListener(transferListener); content.addTransferListener(transferListener) }
    override fun open(dataSpec: DataSpec): Long {
        val d: DataSource = when (dataSpec.uri.scheme) {
            null, "file" -> file
            "content" -> content
            else -> throw java.io.IOException("solo file sul telefono, non " + dataSpec.uri.scheme)
        }
        aperta = d
        return d.open(dataSpec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = (aperta ?: throw java.io.IOException("non aperta")).read(buffer, offset, length)
    override fun getUri(): Uri? = aperta?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = aperta?.responseHeaders ?: emptyMap()
    override fun close() { try { aperta?.close() } finally { aperta = null } }
}

/**
 * MJPEG dentro un .avi = una fila di foto JPEG. Il formato della traccia passa da «video/mjpeg» (serve un decoder video
 * MJPEG, che Android non garantisce) a «image/jpeg»: allora li disegna l'ImageRenderer di media3 con BitmapFactory,
 * un fotogramma al suo tempo. Ogni altro formato passa com'è.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object Mjpeg {
    fun comeFoto(f: Format): Format =
        if (f.sampleMimeType == MimeTypes.VIDEO_MJPEG) f.buildUpon().setSampleMimeType(MimeTypes.IMAGE_JPEG).build() else f

    class Estrattori(private val base: ExtractorsFactory = DefaultExtractorsFactory()) : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = base.createExtractors().map { Avvolto(it) }.toTypedArray()
        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            base.createExtractors(uri, responseHeaders).map { Avvolto(it) }.toTypedArray()
    }

    class Avvolto(private val dentro: Extractor) : Extractor {
        override fun sniff(input: ExtractorInput) = dentro.sniff(input)
        override fun getSniffFailureDetails() = dentro.sniffFailureDetails
        override fun init(output: ExtractorOutput) = dentro.init(Uscita(output))
        override fun read(input: ExtractorInput, seekPosition: PositionHolder) = dentro.read(input, seekPosition)
        override fun seek(position: Long, timeUs: Long) = dentro.seek(position, timeUs)
        override fun release() = dentro.release()
        override fun getUnderlyingImplementation(): Extractor = dentro.underlyingImplementation
    }

    class Uscita(private val out: ExtractorOutput) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = Traccia(out.track(id, type))
        override fun endTracks() = out.endTracks()
        override fun seekMap(seekMap: SeekMap) = out.seekMap(seekMap)
    }

    class Traccia(private val t: TrackOutput) : TrackOutput {
        override fun format(format: Format) = t.format(comeFoto(format))
        override fun durationUs(durationUs: Long) = t.durationUs(durationUs)
        override fun sampleData(input: androidx.media3.common.DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int) =
            t.sampleData(input, length, allowEndOfInput, sampleDataPart)
        override fun sampleData(data: androidx.media3.common.util.ParsableByteArray, length: Int, sampleDataPart: Int) =
            t.sampleData(data, length, sampleDataPart)
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) =
            t.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }
}
