package com.the151universe.storage

import com.the151universe.storage.sort.CloudFinto
import java.io.File
import kotlin.test.*

/** Undo del cestino del cloud senza rileggere il cestino (PC): la voce fatta da [FolderTrash.deleteOne] basta per rimettere. */
class CestinoUndoTest {
    @Test fun rimetteDallaVoceAppenaFatta() {
        val casa = File(System.getProperty("casa.prove") ?: "build/casa-prove", "undo-" + System.nanoTime()).apply { mkdirs() }
        File(casa, "Foto/a.jpg").apply { parentFile.mkdirs(); writeText("abc") }
        val cloud = CloudFinto(casa)
        val e = cloud.list(WebDav.encPath("Foto"), "Foto").single()
        val t = Trashes.forDrive(cloud)
        val entry = t.deleteOne(e)
        assertFalse(File(casa, "Foto/a.jpg").exists(), "nel cestino")
        val voce = TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size, System.currentTimeMillis(), "$entry/${e.name}")
        t.restore(voce)
        assertEquals("abc", File(casa, "Foto/a.jpg").readText(), "Undo lo rimette dov'era")
    }
}
