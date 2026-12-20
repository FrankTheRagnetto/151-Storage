package com.the151universe.storage

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** un bottone
 *  che dice «Sort mode», come «SORT MODE» del PC.
 *  Sort mode sta nella riga del conteggio, subito a
 *  sinistra del bottone della vista; in alto Undo e poi Redo. */
class SortModeBottoneTest {
    private val menu = File("src/main/res/menu/places.xml").readText()
    private val main = File("src/main/res/layout/activity_main.xml").readText()

    @Test fun sortModeNellaRigaAccantoAllaVista() {
        assertTrue("sort_mode è ancora nella barra in alto: «151 Storage» non si legge intero", "@+id/sort_mode\"" !in menu)
        val riga = Regex("""android:id="@\+id/statusRow"[\s\S]*?android:id="@\+id/placeHost"""").find(main)?.value ?: ""
        val ids = Regex("""android:id="@\+id/(\w+)"""").findAll(riga).map { it.groupValues[1] }.filter { it.endsWith("Btn") }.toList()
        assertTrue("nella riga del conteggio Sort mode deve stare subito prima della vista: $ids", ids.takeLast(2) == listOf("sortModeBtn", "viewBtn"))
    }

    /** l'ordine largo come la vista (48dp), così il conteggio di Media ci sta intero.
     *  dentro, sotto l'icona, la parola dell'ordine. */
    @Test fun ordineConLaParola() {
        val o = Regex("""<(\w+)\s+android:id="@\+id/sortBtn"[^>]*>""").find(main)?.value ?: ""
        assertTrue("l'ordine largo come la vista (48dp): $o", "android:layout_width=\"48dp\"" in o)
        assertTrue("manca la parola dell'ordine", "@+id/sortWord\"" in main)
        val grid = File("src/main/java/com/the151universe/storage/shell/Grid.kt").readText()
        assertTrue("la parola non cambia con l'ordine", "sortWord).text = Order.parola(" in grid)
        val parole = (0..4).map { Order.parola(it) }
        assertTrue("una parola per ordine: $parole", parole.toSet().size == 5 && parole.all { it.length <= 4 })
    }

    /** Download nella riga, prima dell'ordine; la parola del bottone è «Sort». */
    @Test fun downloadNellaRigaESort() {
        val riga = Regex("""android:id="@\+id/statusRow"[\s\S]*?android:id="@\+id/placeHost"""").find(main)?.value ?: ""
        val ids = Regex("""android:id="@\+id/(\w+)"""").findAll(riga).map { it.groupValues[1] }.filter { it.endsWith("Btn") }.toList()
        assertTrue("ordine dei bottoni: $ids", ids == listOf("downloadBtn", "sortBtn", "sortModeBtn", "viewBtn"))
        val b = Regex("""android:id="@\+id/sortModeBtn"[\s\S]*?</LinearLayout>""").find(main)?.value ?: ""
        assertTrue("il bottone non dice «Sort»", "android:text=\"@string/sort_short\"" in b)
        val testo = Regex("""<string name="sort_short">([^<]*)</string>""").find(File("src/main/res/values/strings.xml").readText())?.groupValues?.get(1)
        assertTrue("la parola deve essere Sort: $testo", testo == "Sort")
        val cloud = listOf("CloudPane.kt", "CloudCollega.kt", "CloudStriscia.kt", "CloudCestino.kt", "CloudVirtuali.kt", "CloudApri.kt", "CloudSelezione.kt", "CloudRighe.kt").joinToString("\n") { File("src/main/java/com/the151universe/storage/cloud/$it").readText() }
        assertTrue("il chip Download è ancora nella striscia", "chip(w, \"Download\"" !in cloud)
    }

    /** nel Cloud una cartella di sole cartelle offre gli ordini; altrove (Phone) resta A–Z. */
    @Test fun ordiniDelleCartelleDiCartelle() {
        assertTrue(Order.choices("cloud/folders").toList() == listOf(Order.NAME, Order.NEWEST, Order.OLDEST, Order.SIZE))
        assertTrue(Order.choices("folders/folders").toList() == listOf(Order.NAME))
    }

    @Test fun undoASinistraRedoADestra() {
        val iu = menu.indexOf("@+id/undo\""); val ir = menu.indexOf("@+id/redo\"")
        assertTrue("manca Undo o Redo in alto", iu >= 0 && ir >= 0)
        assertTrue("Redo deve stare a destra di Undo", ir > iu)
        val redo = Regex("""<item[^>]*@\+id/redo[^>]*/>""").find(menu)?.value ?: ""
        assertTrue("Redo sempre in vista, mai nel ⋮", "showAsAction=\"always\"" in redo)
    }

    /** il visore crollava dopo ogni ✓ (Undo aggiunto con ordine -1: Android lo rifiuta). Nessun menu.add con ordine negativo. */
    @Test fun nessunOrdineNegativoNeiMenu() {
        val brutti = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f ->
            Regex("""menu\.add\(\s*[^,()]+,\s*[^,()]+,\s*-""").findAll(f.readText()).map { "${f.name}: ${it.value}" } }.toList()
        assertTrue("ordine negativo in un menu: $brutti", brutti.isEmpty())
    }
}
