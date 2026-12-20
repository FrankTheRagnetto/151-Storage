package com.the151universe.storage.pc

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import com.the151universe.storage.Cat

/** I colori del telefono di notte (`res/values-night/colors.xml`): la gemella si riconosce a colpo d'occhio. */
object Tinte {
    val board = Color(0xFF131311)
    val acetate = Color(0xFF1F1E1B)
    val raised = Color(0xFF292824)
    val sunk = Color(0xFF181715)
    val ink = Color(0xFFEEE9DC)
    val inkMuted = Color(0xFFADA697)
    val rowSelected = Color(0x24EEE9DC)
    val seam = Color(0xFF36342F)
    val seamStrong = Color(0xFF6E695E)
    val vermilion = Color(0xFFFF7A5E)
    val softButton = Color(0x1AEEE9DC)
    val softEdge = Color(0x33EEE9DC)
    val photo = Color(0xFF125C55)
    val folder = Color(0xFF84653E)
    val docs = Color(0xFF9E7D4E)
    val cloud = Color(0xFF326C9B)
    // misurati sullo schermo del telefono (telefono di prova, 29/11): briciole e fondo dentro il Cloud
    val cloudVelo = Color(0xFF9EB9D0)
    val cloudScuro = Color(0xFF28567C)
    val carta = Color(0xFF252827)
    val onHueDark = Color(0xFF1C1B18)
    val onHueLight = Color(0xFFFBF8EF)
    /** #so05 i colori delle cartelle: verde = giudicata da lui (il verde di «Sorted»), blu = date vere e solo
     *  roba sua (il blu del Cloud), oro = tutte e due (l'oro degli archivi). */
    val giudicata = Color(0xFF30692C)
    val dateVere = Color(0xFF326C9B)
    val oro = Color(0xFFAF851A)

    // l'errata di notte e le sole velature dello stesso nero del fondo; niente colori a mano fuori di qui
    /** `night-vermilion-wash` di DESIGN.md: il fondo del foglietto d'errata. */
    val vermilionWash = Color(0xFF3A1E17)
    /** Le parole sopra l'errata: inchiostro scaldato dal vermiglio. */
    val inkSuErrata = Color(0xFFE8D9D2)
    /** Etichette sopra le foto (durata, «Starting…», l'avviso del visore). */
    val velo60 = Color(0x99131311)
    /** Le barre sopra un documento o una foto. */
    val velo90 = Color(0xE6131311)
    /** #kb08 il fuoco delle frecce: un bordo d'inchiostro dentro il bottone o la voce ([AnelloFuoco]). */
    val fuoco = ink
    /** Il visore: fondo pieno, la griglia sotto non traspare. */
    val fondoVisore = Color(0xFF131311)
    /** Il riquadro che si trascina per scegliere: il blu del Cloud al 20% col suo velo per bordo. */
    val bandaFondo = cloud.copy(alpha = 0.2f)
    val bandaBordo = cloudVelo
    /** Le parole trovate in un documento: oro al 47%, quella corrente inchiostro al 67%. */
    val trovato = oro.copy(alpha = 0.47f)
    val trovatoQui = ink.copy(alpha = 0.67f)

    /** Le tinte delle sezioni (`Sections.hueRes` del telefono). */
    fun hue(c: Cat): Color = when (c) {
        Cat.ALL -> Color(0xFF2C2A26)
        Cat.PDF -> Color(0xFFA3461B)
        Cat.WORD -> Color(0xFF243B82)
        Cat.EXCEL -> Color(0xFF30692C)
        Cat.PPT -> Color(0xFF8F324F)
        Cat.TEXT -> Color(0xFF52338D)
        Cat.ARCHIVE -> Color(0xFFAF851A)
        Cat.OTHER -> Color(0xFF4F5255)
        Cat.AUDIO -> Color(0xFF535F19)
    }

    /** Inchiostro col contrasto più alto sulla tinta (`Sections.onHue`). */
    fun onHue(c: Color): Color {
        fun lum(x: Color): Double {
            fun ch(v: Float) = if (v <= 0.03928f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * ch(x.red) + 0.7152 * ch(x.green) + 0.0722 * ch(x.blue)
        }
        fun contrast(a: Color, b: Color) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)
        return if (contrast(onHueDark, c) >= contrast(onHueLight, c)) onHueDark else onHueLight
    }
}

object Caratteri {
    val condensed = FontFamily(Font("font/archivo_condensed_bold.ttf", FontWeight.Bold))
    val archivo = FontFamily(
        Font("font/archivo_regular.ttf", FontWeight.Normal),
        Font("font/archivo_medium.ttf", FontWeight.Medium),
        Font("font/archivo_semibold.ttf", FontWeight.SemiBold),
        Font("font/archivo_bold.ttf", FontWeight.Bold),
    )
    val mono = FontFamily(Font("font/mono_regular.ttf", FontWeight.Normal), Font("font/mono_medium.ttf", FontWeight.Medium))
    /** «Garamond explains» — ogni frase che l'app dice (dialoghi, vuoti, errata), come sul telefono. */
    val garamond = FontFamily(Font("font/garamond_regular.ttf", FontWeight.Normal), Font("font/garamond_medium.ttf", FontWeight.Medium))
}

/**
 * #sg06 (audit §11) la scala dei caratteri di DESIGN.md, una sola: prima 13 grandezze scritte a mano (11–48 sp).
 * I numeri (Mono) stanno a [meta]; le etichette e i bottoni a [label]; le frasi in Garamond a [prosa].
 */
object Testo {
    val display = 26.sp
    val headline = 22.sp
    val title = 17.sp
    val body = 15.sp
    val label = 14.sp
    val meta = 12.sp
    val badge = 11.sp
    /** Garamond 17/24: dialoghi, vuoti, errata. */
    val prosa get() = TextStyle(fontFamily = Caratteri.garamond, fontSize = 17.sp, lineHeight = 24.sp)
    /** Garamond 16/22: la frase di un foglietto vuoto. */
    val prosaPiccola get() = TextStyle(fontFamily = Caratteri.garamond, fontSize = 16.sp, lineHeight = 22.sp)
    /** Il passo delle maiuscole di bottoni e linguette (+0.04em). */
    val passo = 0.04.em
}

/** #sg06 (audit §11) i raggi di DESIGN.md: taglio 4 (bottoni, bollini, tessere), foglio 6 (dialoghi, errata, linguette). */
object Forme {
    val taglio = RoundedCornerShape(4.dp)
    val foglio = RoundedCornerShape(6.dp)
    /** Linguette e briciole: 6 in alto, aperte in basso, si fondono nel foglio sotto. */
    val linguetta = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
}

/** #sg06 (audit §11) i passi di spazio di DESIGN.md: 3, 4, 8, 12, 16, 22, 24, 32. */
object Spazi {
    val minimo = 3.dp
    val stretto = 4.dp
    val piccolo = 8.dp
    val medio = 12.dp
    val largo = 16.dp
    val foglio = 22.dp
    val ampio = 24.dp
    val grande = 32.dp
}

/**
 * #sg06 (audit §3) il movimento del PC, lo stesso del telefono (`Motion` in Widgets.kt): la cerniera dei posti a 90 ms,
 * il resto 150 (corto) o 200 (medio) con la curva decelerate 1.5. Niente di infinito, niente di estremo.
 */
object Moto {
    const val CERNIERA = 90
    const val CORTO = 150
    const val MEDIO = 200
    /** Dopo quanto un bottone solo-icona dice il suo nome. */
    const val SUGGERIMENTO = 500
    /** Dopo quanto un caricamento si dice a parole (prima bastano i segnaposti fermi). */
    const val PAROLA_DI_ATTESA = 400L
    /**
     * CubicBezierEasing(0, 0, .33, 1) di Compose lancia
     * «has no solution at 0.99997…» a fine animazione (arrotondamento col primo punto a x=0): l'eccezione sul filo dello
     * schermo fermava le animazioni e i tasti. Ora la decelerate 1.5 del telefono in forma chiusa: 1-(1-x)³, mai un errore.
     */
    val curva = Easing { x -> val r = 1f - x.coerceIn(0f, 1f); 1f - r * r * r }
    fun <T> corto() = tween<T>(CORTO, easing = curva)
    fun <T> medio() = tween<T>(MEDIO, easing = curva)
}

/**
 * Le icone del telefono (`res/drawable/ic_*.xml`) lette sul PC: solo riquadro e tracciati, il colore lo dà chi la
 * disegna (sul telefono `android:tint`). Il lettore di Compose non accetta i riferimenti Android (`@color`, `?attr`).
 */
object Icone {
    private val cache = HashMap<String, ImageVector>()

    operator fun get(nome: String): ImageVector = synchronized(cache) { cache.getOrPut(nome) { leggi(nome) } }

    private fun leggi(nome: String): ImageVector {
        val xml = Icone::class.java.classLoader.getResourceAsStream("drawable/$nome.xml")?.bufferedReader()?.readText()
            ?: error("icona $nome assente")
        fun num(attr: String) = Regex("android:$attr=\"([0-9.]+)").find(xml)?.groupValues?.get(1)?.toFloat() ?: 24f
        val b = ImageVector.Builder(nome, num("width").dp, num("height").dp, num("viewportWidth"), num("viewportHeight"))
        for (m in Regex("<path([^>]*)>").findAll(xml)) {
            val attrs = m.groupValues[1]
            val data = Regex("android:pathData=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1) ?: continue
            val stroke = Regex("android:strokeWidth=\"([0-9.]+)\"").find(attrs)?.groupValues?.get(1)?.toFloat()
            val haFill = !attrs.contains("android:fillColor=\"#00") && (attrs.contains("fillColor") || stroke == null)
            b.addPath(
                pathData = addPathNodes(data),
                fill = if (haFill) SolidColor(Color.White) else null,
                stroke = stroke?.let { SolidColor(Color.White) },
                strokeLineWidth = stroke ?: 0f,
            )
        }
        return b.build()
    }
}

/**
 * Le tinte di un posto dentro la sua finestra (briciole, fondo, scelta): il Cloud ha quelle misurate sul telefono, gli
 * altri posti le stesse proporzioni sul loro colore (velo = a metà verso il bianco, scuro = 80%).
 */
class Tono(val base: Color, val icona: String,
           val velo: Color = androidx.compose.ui.graphics.lerp(base, Color.White, 0.53f),
           val scuro: Color = Color(base.red * 0.8f, base.green * 0.8f, base.blue * 0.8f))

val TonoCloud = Tono(Tinte.cloud, "ic_cloud", Tinte.cloudVelo, Tinte.cloudScuro)
val TonoPc = Tono(Tinte.folder, "ic_folder")
val LocalTono = androidx.compose.runtime.staticCompositionLocalOf { TonoCloud }
val TonoMedia = Tono(Tinte.photo, "ic_photos")
val TonoDocs = Tono(Tinte.docs, "ic_documents")
