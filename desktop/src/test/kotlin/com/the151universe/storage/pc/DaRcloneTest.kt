package com.the151universe.storage.pc

import kotlin.test.Test
import kotlin.test.assertEquals

/** Dai remote di rclone si prendono solo gli SFTP con una chiave; mai uno con la password. Dati finti. */
class DaRcloneTest {
    @Test fun soloSftpConChiave() {
        val dump = """{
          "box": {"type":"sftp","host":"esempio.test","port":"23","user":"u1","key_file":"~/.ssh/k","known_hosts_file":"~/.ssh/kh"},
          "conpassword": {"type":"sftp","host":"altro.test","user":"u2","pass":"xxx"},
          "drive": {"type":"onedrive","token":"t"}
        }"""
        val r = DaRclone.leggi(dump)
        assertEquals(listOf("box"), r.keys.toList())
        val c = r.getValue("box")
        assertEquals("esempio.test", c.host); assertEquals(23, c.port); assertEquals("u1", c.user)
        assertEquals(System.getProperty("user.home") + "/.ssh/k", c.keyFile)
        assertEquals("box", c.label)
    }

    @Test fun dumpRottoNonRompe() = assertEquals(0, DaRclone.leggi("non json").size)
}
