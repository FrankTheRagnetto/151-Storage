package com.the151universe.storage

import com.the151universe.storage.sort.CloudFinto
import org.json.JSONObject
import java.io.File
import kotlin.test.*

/**
 * la catena dei gesti
 * si scrive su disco e una catena NUOVA sullo stesso file (= l'app chiusa e riaperta) disfa ancora, nell'ordine giusto.
 */
class CatenaGestiTest {
    private fun casa() = File(System.getProperty("casa.prove") ?: "build/casa-prove", "catena-" + System.nanoTime()).apply { mkdirs() }

    @Test fun scriviRiapriDisfaNellOrdineGiusto() {
        val f = File(casa(), "gesti.json")
        val c = CatenaGesti(f)
        c.aggiungi(CatenaGesti.GIUDIZIO, "a.jpg", "Foto/a.jpg", "cloud", JSONObject().put("n", 1))
        c.aggiungi(CatenaGesti.SPOSTA, "b.jpg", "Foto/b.jpg", "cloud", JSONObject().put("n", 2))
        c.aggiungi(CatenaGesti.CESTINO, "c.jpg", "Foto/c.jpg", "cloud", JSONObject().put("n", 3))
        assertTrue(f.isFile, "scritta su disco")
        assertTrue(f.parentFile.listFiles()!!.none { it.name.endsWith(".tmp") }, "niente provvisori lasciati")

        // «chiusa e riaperta»: un'altra catena, stesso file
        val r = CatenaGesti(f)
        assertEquals(3, r.quante())
        val fatti = ArrayList<Int>()
        repeat(3) { r.disfaUltimo { v -> fatti += v.dati.getInt("n"); CatenaGesti.Esito.Fatto("ok ${v.nome}") } }
        assertEquals(listOf(3, 2, 1), fatti, "dal più nuovo al più vecchio")
        assertNull(r.disfaUltimo { CatenaGesti.Esito.Fatto("") }, "niente più da disfare")
        assertEquals(0, CatenaGesti(f).quante(), "e su disco non resta niente")
    }

    @Test fun unaVoceSiDisfaUnaVoltaSola() {
        val c = CatenaGesti(File(casa(), "g.json"))
        val v = c.aggiungi(CatenaGesti.CESTINO, "a", "a", "cloud", JSONObject())
        var n = 0
        assertNotNull(c.disfa(v) { n++; CatenaGesti.Esito.Fatto("") })
        assertNull(c.disfa(v) { n++; CatenaGesti.Esito.Fatto("") }, "l'Undo a schermo dopo Ctrl+Z non rifà niente")
        assertEquals(1, n)
    }

    @Test fun sparitaSiSaltaErroreResta() {
        val f = File(casa(), "g.json")
        val c = CatenaGesti(f)
        c.aggiungi(CatenaGesti.GIUDIZIO, "vecchia.jpg", "x", "cloud", JSONObject().put("n", 1))
        c.aggiungi(CatenaGesti.CESTINO, "sparita.jpg", "y", "cloud", JSONObject().put("n", 2))
        val d = c.disfaUltimo { v -> if (v.dati.getInt("n") == 2) CatenaGesti.Esito.Sparito("«sparita.jpg» isn't in the trash any more") else CatenaGesti.Esito.Fatto("«vecchia.jpg» is back as it was") }!!
        assertEquals("vecchia.jpg", d.voce?.nome, "la non più disfabile si salta")
        assertTrue(d.esito is CatenaGesti.Esito.Fatto)
        assertTrue(d.esito.testo.contains("skipped") && d.esito.testo.contains("sparita.jpg"), "e lo dice: " + d.esito.testo)
        assertEquals(0, c.quante())

        c.aggiungi(CatenaGesti.SPOSTA, "rete.jpg", "z", "cloud", JSONObject())
        val e = c.disfaUltimo { CatenaGesti.Esito.Errore("Can't reach the cloud") }!!
        assertTrue(e.esito is CatenaGesti.Esito.Errore)
        assertEquals(1, CatenaGesti(f).quante(), "non riuscita per la rete: resta (anche su disco), il prossimo Undo riprova")
    }

    @Test fun ilTettoTieneLePiuNuove() {
        val c = CatenaGesti(File(casa(), "g.json"), tetto = 3)
        repeat(5) { c.aggiungi(CatenaGesti.GIUDIZIO, "n$it", "", "cloud", JSONObject()) }
        assertEquals(listOf("n2", "n3", "n4"), c.tutte().map { it.nome })
    }

    @Test fun fileRottoNonFermaLApp() {
        val f = File(casa(), "g.json").apply { writeText("{non è json") }
        val c = CatenaGesti(f)
        assertTrue(c.vuota())
        c.aggiungi(CatenaGesti.GIUDIZIO, "a", "", "cloud", JSONObject())
        assertEquals(1, CatenaGesti(f).quante())
    }

    /** Il cestino del cloud disfatto DOPO la riapertura: il file torna dov'era, con i soli dati scritti nella catena. */
    @Test fun cestinoDelCloudDisfattoDopoLaRiapertura() {
        val casa = casa()
        File(casa, "Foto/a.jpg").apply { parentFile.mkdirs(); writeText("abc") }
        val cloud = CloudFinto(casa)
        val e = cloud.list(WebDav.encPath("Foto"), "Foto").single()
        val entry = Trashes.forDrive(cloud).deleteOne(e)
        val item = TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size, System.currentTimeMillis(), "$entry/${e.name}")
        val f = File(casa, "gesti.json")
        CatenaGesti(f).aggiungi(CatenaGesti.CESTINO, e.name, e.path, "cloud", JSONObject().put("voci", org.json.JSONArray().put(CatenaGesti.cestinoJson(item))))
        assertFalse(File(casa, "Foto/a.jpg").exists())

        val d = CatenaGesti(f).disfaUltimo { v -> CatenaGesti.rimettiDalCestino(null, cloud, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::cestinoDa)) }!!
        assertTrue(d.esito is CatenaGesti.Esito.Fatto, d.esito.testo)
        assertEquals("abc", File(casa, "Foto/a.jpg").readText())

        // di nuovo nel cestino e poi svuotato: la voce non è più disfabile, si dice, niente errore
        val entry2 = Trashes.forDrive(cloud).deleteOne(cloud.list(WebDav.encPath("Foto"), "Foto").single())
        val item2 = TrashItem(entry2.substringAfterLast('/'), "a.jpg", "Foto/a.jpg", false, 3, System.currentTimeMillis(), "$entry2/a.jpg")
        Trashes.forDrive(cloud).purge(item2)
        val esito = CatenaGesti.rimettiDalCestino(null, cloud, listOf(item2))
        assertTrue(esito is CatenaGesti.Esito.Sparito, esito.testo)
    }

    // ------------------------------------------------------------------ #rd13 Redo («add a redo button next to undo»)

    /** Un esecutore finto: «stato» è un numero; disfare e rifare lo scambiano coi dati della voce, e dicono il loro inverso. */
    private class Interruttore { var stato = 0
        fun esegui(v: CatenaGesti.Voce): CatenaGesti.Esito {
            val prima = stato; stato = v.dati.getInt("torna")
            return CatenaGesti.Esito.Fatto("ok", CatenaGesti.Inverso(v.tipo, JSONObject().put("torna", prima)))
        }
    }

    @Test fun redoRifaNellOrdineGiustoAncheDopoLaRiapertura() {
        val f = File(casa(), "gesti.json")
        val s = Interruttore()
        val c = CatenaGesti(f)
        s.stato = 1; c.aggiungi(CatenaGesti.GIUDIZIO, "uno", "", "cloud", JSONObject().put("torna", 0))
        s.stato = 2; c.aggiungi(CatenaGesti.GIUDIZIO, "due", "", "cloud", JSONObject().put("torna", 1))
        assertFalse(c.daRifare(), "niente da rifare prima di un Undo")
        c.disfaUltimo(s::esegui); assertEquals(1, s.stato)
        c.disfaUltimo(s::esegui); assertEquals(0, s.stato)
        assertEquals(2, c.quanteDaRifare())

        val r = CatenaGesti(f) // chiusa e riaperta
        assertEquals(2, r.quanteDaRifare(), "la pila da rifare non è su disco")
        assertEquals("uno", r.rifaiUltimo(s::esegui)?.voce?.nome, "si rifà prima l'ultimo disfatto"); assertEquals(1, s.stato)
        assertEquals("due", r.rifaiUltimo(s::esegui)?.voce?.nome); assertEquals(2, s.stato)
        assertNull(r.rifaiUltimo(s::esegui), "niente più da rifare")
        // rifatti, Undo li disfa di nuovo
        r.disfaUltimo(s::esegui); assertEquals(1, s.stato)
        assertEquals(1, CatenaGesti(f).quanteDaRifare())
    }

    /** telefono di prova 13/12: il Redo di una stella diceva «is back as it was» (la frase dell'Undo). */
    @Test fun ilRedoDiUnGiudizioDiceRedone() {
        val c = CatenaGesti(File(casa(), "g.json"))
        c.aggiungi(CatenaGesti.GIUDIZIO, "a.jpg", "", "cloud", JSONObject().put("segni", org.json.JSONArray()))
        val esegui: (CatenaGesti.Voce) -> CatenaGesti.Esito = { v -> CatenaGesti.Esito.Fatto(CatenaGesti.fraseGiudizio(v, 1),
            CatenaGesti.Inverso(CatenaGesti.GIUDIZIO, CatenaGesti.giudizioInverso(v, org.json.JSONArray()))) }
        assertEquals("«a.jpg» is back as it was", c.disfaUltimo(esegui)!!.esito.testo)
        assertEquals("Redone: «a.jpg»", c.rifaiUltimo(esegui)!!.esito.testo)
        assertEquals("«a.jpg» is back as it was", c.disfaUltimo(esegui)!!.esito.testo, "dopo il Redo, l'Undo torna a dire la sua")
    }

    @Test fun unGestoNuovoSvuotaIlRedo() {
        val c = CatenaGesti(File(casa(), "g.json")); val s = Interruttore()
        c.aggiungi(CatenaGesti.GIUDIZIO, "a", "", "cloud", JSONObject().put("torna", 0))
        c.disfaUltimo(s::esegui); assertTrue(c.daRifare())
        c.aggiungi(CatenaGesti.GIUDIZIO, "b", "", "cloud", JSONObject().put("torna", 0))
        assertFalse(c.daRifare(), "dopo un gesto nuovo il Redo non vale più")
    }

    @Test fun undoSenzaInversoSvuotaIlRedoRedoNonRiuscitoResta() {
        val f = File(casa(), "g.json"); val c = CatenaGesti(f); val s = Interruttore()
        c.aggiungi(CatenaGesti.GIUDIZIO, "a", "", "cloud", JSONObject().put("torna", 0))
        c.aggiungi(CatenaGesti.CESTINO, "b", "", "pc", JSONObject())
        c.disfaUltimo { CatenaGesti.Esito.Fatto("rimesso") }       // sa disfare, non sa rifare
        assertFalse(c.daRifare())
        c.disfaUltimo(s::esegui); assertTrue(c.daRifare())
        val e = c.rifaiUltimo { CatenaGesti.Esito.Errore("Can't reach the cloud") }!!
        assertTrue(e.esito is CatenaGesti.Esito.Errore)
        assertEquals(1, CatenaGesti(f).quanteDaRifare(), "Redo non riuscito per la rete: resta, il prossimo Redo riprova")
    }

    /** Il cestino del cloud: Undo lo rimette, Redo lo ributta (davvero, sul cloud finto), Undo lo rimette ancora. */
    @Test fun cestinoDelCloudUndoRedoUndo() {
        val casa = casa()
        File(casa, "Foto/a.jpg").apply { parentFile.mkdirs(); writeText("abc") }
        val cloud = CloudFinto(casa)
        val e = cloud.list(WebDav.encPath("Foto"), "Foto").single()
        val entry = Trashes.forDrive(cloud).deleteOne(e)
        val item = TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size, System.currentTimeMillis(), "$entry/${e.name}")
        val f = File(casa, "gesti.json")
        CatenaGesti(f).aggiungi(CatenaGesti.CESTINO, e.name, e.path, "cloud", JSONObject().put("voci", org.json.JSONArray().put(CatenaGesti.cestinoJson(item))))
        val esegui: (CatenaGesti.Voce) -> CatenaGesti.Esito = { v -> when (v.tipo) {
            CatenaGesti.CESTINO -> CatenaGesti.rimettiDalCestino(null, cloud, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::cestinoDa))
            CatenaGesti.RICESTINA -> CatenaGesti.ributtaNelCestino(null, cloud, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::voceDa))
            else -> CatenaGesti.Esito.Sparito("?") } }

        CatenaGesti(f).disfaUltimo(esegui)
        assertEquals("abc", File(casa, "Foto/a.jpg").readText())
        val r = CatenaGesti(f).rifaiUltimo(esegui)!!
        assertTrue(r.esito is CatenaGesti.Esito.Fatto, r.esito.testo)
        assertFalse(File(casa, "Foto/a.jpg").exists(), "Redo non l'ha rimessa nel cestino")
        val u = CatenaGesti(f).disfaUltimo(esegui)!!
        assertTrue(u.esito is CatenaGesti.Esito.Fatto, u.esito.testo)
        assertEquals("abc", File(casa, "Foto/a.jpg").readText(), "dopo il Redo, Undo non la rimette")
    }
}
