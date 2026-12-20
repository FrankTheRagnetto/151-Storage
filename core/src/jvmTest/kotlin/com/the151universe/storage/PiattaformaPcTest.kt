package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals

/** Sul PC i percorsi del cloud si scrivono come sul telefono (android.net.Uri), se no stelle e anteprime non combaciano. */
class PiattaformaPcTest {
    @Test fun codificaComeAndroid() {
        assertEquals("a%20b%2Fc", uriEncode("a b/c"))
        assertEquals("caff%C3%A8%20(1).jpg", uriEncode("caffè (1).jpg"))
        assertEquals("-_.!~*'()", uriEncode("-_.!~*'()"))
        assertEquals("%2B%26%3D%3F%23%25", uriEncode("+&=?#%"))
    }

    @Test fun decodificaComeAndroid() {
        assertEquals("a b/caffè", uriDecode("a%20b%2Fcaff%C3%A8"))
        assertEquals("a+b", uriDecode("a+b"))
        assertEquals("100%", uriDecode("100%"))
        for (s in listOf("Camera/2026/10 2026/IMG_1.jpg", "Documents/To Sort/è à ò.pdf", "x (1)+y.mp4"))
            assertEquals(s, uriDecode(uriEncode(s)))
    }

    @Test fun percorsoDiUnIndirizzo() {
        assertEquals("/remote.php/dav files", uriPath("https://u1.example.com/remote.php/dav%20files?x=1"))
        assertEquals("/remote.php/dav%20files", uriEncodedPath("https://u1.example.com/remote.php/dav%20files#a"))
        assertEquals(null, uriPath("https://u1.example.com"))
        assertEquals("/a/b", uriEncodedPath("/a/b"))
    }

    @Test fun tipoDeiFile() {
        assertEquals("image/jpeg", mimePerNome("IMG_1.JPG"))
        assertEquals("image/heic", mimePerNome("a.heic"))
        assertEquals("video/x-matroska", mimePerNome("a.mkv"))
        assertEquals("application/octet-stream", mimePerNome("senza"))
    }
}
