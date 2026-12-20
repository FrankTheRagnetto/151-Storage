package com.the151universe.storage

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.TrackOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #f89k «avi senza Samsung»: chi suona un video. Un .avi sul telefono → media3; un .mp4 (e ogni altro formato) → il
 * lettore del telefono, come prima. Lo streaming del cloud non passa MAI a media3 (niente rete nel ripiego).
 */
class RipiegoTest {
    @Test fun aviSulTelefonoVaAMedia3() {
        assertEquals(Ripiego.Lettore.MEDIA3, Ripiego.primo("vacanze.avi", "video/avi", "content"))
        assertEquals(Ripiego.Lettore.MEDIA3, Ripiego.primo("VACANZE.AVI", null, "file"))
        // il nome senza estensione, ma il tipo lo dice
        assertEquals(Ripiego.Lettore.MEDIA3, Ripiego.primo("clip", "video/x-msvideo", "content"))
    }

    @Test fun mp4EAltriRestanoAlTelefono() {
        assertEquals(Ripiego.Lettore.PIATTAFORMA, Ripiego.primo("video.mp4", "video/mp4", "content"))
        assertEquals(Ripiego.Lettore.PIATTAFORMA, Ripiego.primo("clip.mkv", "video/x-matroska", "file"))
        assertEquals(Ripiego.Lettore.PIATTAFORMA, Ripiego.primo("film.mov", "video/quicktime", "content"))
        // «avi» dentro il nome non basta
        assertEquals(Ripiego.Lettore.PIATTAFORMA, Ripiego.primo("avi.mp4", "video/mp4", "content"))
    }

    @Test fun loStreamingDelCloudNonVaMaiAMedia3() {
        assertEquals(Ripiego.Lettore.PIATTAFORMA, Ripiego.primo("vacanze.avi", "video/avi", "http"))
        assertNull(Ripiego.dopoErrore("http"))
        assertNull(Ripiego.dopoErrore("https"))
        assertNull(Ripiego.dopoErrore(null))
    }

    @Test fun dopoUnErroreSulTelefonoSiRiprovaConMedia3() {
        assertEquals(Ripiego.Lettore.MEDIA3, Ripiego.dopoErrore("content"))
        assertEquals(Ripiego.Lettore.MEDIA3, Ripiego.dopoErrore("file"))
    }

    /** Residuo un .avi del cloud su un telefono senza estrattore .avi si scarica prima; su Samsung resta lo streaming. */
    @Test fun aviDelCloudSenzaEstrattoreSiScaricaPrima() {
        assertEquals(Ripiego.Cloud.SCARICA_PRIMA, Ripiego.dalCloud("vacanze.avi", "video/avi", piattaformaApreAvi = { false }))
        assertEquals(Ripiego.Cloud.SCARICA_PRIMA, Ripiego.dalCloud("CLIP.AVI", null, piattaformaApreAvi = { false }))
        assertEquals(Ripiego.Cloud.SCARICA_PRIMA, Ripiego.dalCloud("clip", "video/x-msvideo", piattaformaApreAvi = { false }))
    }

    @Test fun aviDelCloudSuSamsungRestaInStreaming() {
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("vacanze.avi", "video/avi", piattaformaApreAvi = { true }))
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("CLIP.AVI", null, piattaformaApreAvi = { true }))
    }

    /** Lo streaming di un .avi del cloud fallisce lo stesso (prova sbagliata): si scarica; un mp4 che fallisce resta un errore. */
    @Test fun streamingAviFallitoSiScarica() {
        assertEquals(Ripiego.Cloud.SCARICA_PRIMA, Ripiego.dopoErroreCloud("vacanze.avi", "video/avi"))
        assertNull(Ripiego.dopoErroreCloud("video.mp4", "video/mp4"))
    }

    @Test fun mp4DelCloudRestaInStreaming() {
        // per un mp4 la prova dell'estrattore non si fa nemmeno
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("video.mp4", "video/mp4") { throw AssertionError("prova fatta per un mp4") })
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("video.mp4", "video/mp4", piattaformaApreAvi = { false }))
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("video.mp4", "video/mp4", piattaformaApreAvi = { true }))
        assertEquals(Ripiego.Cloud.STREAMING, Ripiego.dalCloud("avi.mkv", "video/x-matroska", piattaformaApreAvi = { false }))
    }

    /** I fotogrammi MJPEG diventano foto JPEG (li disegna Android); gli altri formati passano identici. */
    @Test fun mjpegDiventaFotoGliAltriNo() {
        val visti = ArrayList<Format>()
        val sotto = object : TrackOutput {
            override fun format(format: Format) { visti += format }
            override fun sampleData(input: androidx.media3.common.DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int) = 0
            override fun sampleData(data: androidx.media3.common.util.ParsableByteArray, length: Int, sampleDataPart: Int) {}
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {}
        }
        val t = Mjpeg.Traccia(sotto)
        t.format(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_MJPEG).setWidth(320).setHeight(240).build())
        t.format(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(320).setHeight(240).build())
        t.format(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).build())
        assertEquals(MimeTypes.IMAGE_JPEG, visti[0].sampleMimeType)
        assertEquals(320, visti[0].width)
        assertEquals(MimeTypes.VIDEO_H264, visti[1].sampleMimeType)
        assertEquals(MimeTypes.AUDIO_RAW, visti[2].sampleMimeType)
    }
}
