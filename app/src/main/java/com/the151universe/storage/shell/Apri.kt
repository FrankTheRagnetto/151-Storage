package com.the151universe.storage

/**
 * Storage come LETTORE di ogni file che un'altra app apre (ACTION_VIEW). Due porte, nessuna nuova:
 * le foto e i video vanno dritti al visore della galleria ([MediaActivity]), tutto il resto a [ViewerActivity], che
 * guarda i byte e, se dentro c'è una foto o un video, passa lui a [MediaActivity]. Qui l'elenco delle FOTO che
 * [MediaActivity] dichiara nel manifest: la prova `ApriTest` controlla che manifest e tabella dicano la stessa cosa,
 * e che nessun tipo sia dichiarato da entrambe le porte (Android mostrerebbe «151 Storage» due volte nella scelta).
 */
object Apri {
    /** Estensione → tipo delle foto: la tabella unica sta in core ([Tipi.FOTO_EXT]). */
    val FOTO_EXT: Map<String, String> get() = Tipi.FOTO_EXT

    /** Le foto che [MediaActivity] prende da «Apri con»: i tipi della tabella più i nomi «storti» che usano le app vere. */
    val FOTO_MIME: Set<String> = FOTO_EXT.values.toSortedSet() + sortedSetOf(
        "image/jpg", "image/pjpeg", "image/x-png", "image/x-ms-bmp", "image/x-bmp", "image/vnd.microsoft.icon",
        "image/heic-sequence", "image/heif-sequence",
    )
}
