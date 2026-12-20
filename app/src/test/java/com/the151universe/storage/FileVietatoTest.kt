package com.the151universe.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** un'altra app non ci fa mostrare i nostri file privati; i file di tutti si aprono come prima. */
class FileVietatoTest {
    private val nostra = "com.the151universe.storage.files"
    private val radici = listOf("/data/user/0/com.the151universe.storage", "/data/data/com.the151universe.storage",
        "/storage/emulated/0/Android/data/com.the151universe.storage")

    private fun vietato(schema: String, aut: String?, primo: String?, p: String?, gettone: Boolean = false) =
        fileVietato(schema, aut, primo, p, nostra, radici, gettone)

    @Test fun fileDentroLeRadiciPrivateVietato() {
        assertTrue(vietato("file", null, null, "/data/user/0/com.the151universe.storage/shared_prefs/cloud.xml"))
        assertTrue(vietato("file", null, null, "/data/data/com.the151universe.storage/files/uploads.json"))
        assertTrue(vietato("file", null, null, "/storage/emulated/0/Android/data/com.the151universe.storage/cache/cloud/a.pdf"))
        assertTrue(vietato("file", null, null, "/data/data/com.the151universe.storage"))
        assertTrue(vietato("file", null, null, null))
    }

    @Test fun fileDiTuttiPassa() {
        assertFalse(vietato("file", null, null, "/storage/emulated/0/Download/nota.pdf"))
        // stesso prefisso ma un'altra app: non è nostro
        assertFalse(vietato("file", null, null, "/data/data/com.the151universe.storage.altra/x.pdf"))
    }

    @Test fun nostroProviderFuoriDaStorageVietato() {
        assertTrue(vietato("content", nostra, "cloud", null))
        assertTrue(vietato("content", nostra, "offline", null))
        assertTrue(vietato("content", nostra, null, null))
        assertFalse(vietato("content", nostra, "storage", null))
        assertFalse(vietato("content", "com.android.externalstorage.documents", "document", null))
    }

    @Test fun colGettoneNostroPassaTutto() {
        assertFalse(vietato("file", null, null, "/data/data/com.the151universe.storage/files/x.pdf", gettone = true))
        assertFalse(vietato("content", nostra, "cloud", null, gettone = true))
    }
}
