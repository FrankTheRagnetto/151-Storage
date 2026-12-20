package com.the151universe.storage

/**
 * #f89k «avi senza Samsung» (registro 01/12): gli .avi si aprivano solo sui Samsung (l'estrattore SEC); su LineageOS/AOSP
 * il lettore del telefono dice «cannot create extractor». Chi suona un video lo decide qui, e il ripiego (media3,
 * [LettoreMedia3]) entra SOLO in due casi: un .avi, o il lettore del telefono che ha appena detto errore. Mai per un
 * video del cloud che arriva in streaming (il lettore media3 non ha rete): lì resta il percorso di sempre.
 * Residuo un .avi del cloud su un telefono senza l'estrattore .avi ([ProvaAvi]) non va in streaming
 * (fallirebbe): [dalCloud] dice «scarica prima» — giù in cache come ogni file del cloud aperto ([CloudFiles.fetch]:
 * `.part`, dimensione controllata, rinomina), poi il ripiego media3 sul file locale. Sui Samsung lo streaming resta.
 */
object Ripiego {
    enum class Lettore { PIATTAFORMA, MEDIA3 }
    /** Un video del cloud non ancora sul telefono: in streaming col lettore del telefono, o prima giù e poi media3. */
    enum class Cloud { STREAMING, SCARICA_PRIMA }

    private val AVI_MIME = setOf("video/avi", "video/x-msvideo", "video/msvideo", "video/vnd.avi")

    fun avi(nome: String, mime: String?): Boolean =
        nome.endsWith(".avi", ignoreCase = true) || mime?.lowercase() in AVI_MIME

    /** Un file già sul telefono: dalla galleria (content://) o una copia nella cartella dell'app (file://). */
    fun sulTelefono(schema: String?): Boolean = schema == "file" || schema == "content"

    /** Il primo lettore: media3 per gli .avi sul telefono; tutto il resto il lettore del telefono, come prima. */
    fun primo(nome: String, mime: String?, schema: String?): Lettore =
        if (avi(nome, mime) && sulTelefono(schema)) Lettore.MEDIA3 else Lettore.PIATTAFORMA

    /** Il lettore del telefono ha detto errore: una seconda prova con media3, solo per un file sul telefono. */
    fun dopoErrore(schema: String?): Lettore? = if (sulTelefono(schema)) Lettore.MEDIA3 else null

    /** Un video del cloud senza copia sul telefono: un .avi senza l'estrattore del telefono si scarica prima; il resto in streaming. */
    fun dalCloud(nome: String, mime: String?, piattaformaApreAvi: () -> Boolean): Cloud =
        if (avi(nome, mime) && !piattaformaApreAvi()) Cloud.SCARICA_PRIMA else Cloud.STREAMING // la prova solo per un .avi

    /** Lo streaming del cloud ha detto errore: un .avi si scarica e riprova con media3; il resto resta un errore. */
    fun dopoErroreCloud(nome: String, mime: String?): Cloud? = if (avi(nome, mime)) Cloud.SCARICA_PRIMA else null
}

/**
 * Il lettore del telefono sa aprire un .avi? Non lo dice la marca: il telefono di prova di prova è un Samsung con LineageOS e non ha
 * l'estrattore SEC. Si chiede al telefono stesso: [MediaExtractor] su un .avi minuscolo dentro l'app (`res/raw/prova_avi.avi`,
 * 16×16, un fotogramma MJPEG, ~6 kB): una traccia = sì, «Failed to instantiate extractor» = no. Una volta per processo.
 */
object ProvaAvi {
    @Volatile private var esito: Boolean? = null

    fun piattaformaApreAvi(ctx: android.content.Context): Boolean = esito ?: prova(ctx).also { esito = it }

    private fun prova(ctx: android.content.Context): Boolean {
        val dati = try { ctx.resources.openRawResource(R.raw.prova_avi).use { it.readBytes() } } catch (_: Exception) { return false }
        val x = android.media.MediaExtractor()
        return try {
            x.setDataSource(object : android.media.MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= dati.size) return -1
                    val n = minOf(size.toLong(), dati.size - position).toInt()
                    System.arraycopy(dati, position.toInt(), buffer, offset, n); return n
                }
                override fun getSize(): Long = dati.size.toLong()
                override fun close() {}
            })
            x.trackCount > 0
        } catch (_: Exception) { false } finally { try { x.release() } catch (_: Exception) {} }
    }
}
