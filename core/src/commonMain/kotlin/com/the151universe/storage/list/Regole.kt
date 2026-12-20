package com.the151universe.storage

import java.io.File
import java.security.MessageDigest

/** Regole senza apparecchio usate dalla lista ([CloudList]) e dall'indice ([Index]) di telefono e PC. */
object Regole {
    /**
     * una foto spostata FUORI da Camera/ (la lista
     * delle foto è solo Camera/ quando c'è, [CloudList.publish]) esce da Random, Un giorno a caso, Oggi negli anni;
     * prima la si mostrava nel posto nuovo. Percorsi pieni dalla radice.
     */
    fun staysInPhotos(was: String, now: String): Boolean {
        val w = was.trim('/'); val n = now.trim('/')
        if (n == w) return true
        val foot = Regex("""^(?:active/)?Camera/""")
        return !(foot.containsMatchIn(w) && !foot.containsMatchIn(n))
    }
}

/** Dove stanno le anteprime del cloud fatte sull'apparecchio, e il loro nome dal percorso (come `CloudThumbs` del telefono). */
object NomiAnteprime {
    fun dir(ctx: Context) = File(cartellaDati(ctx), "cloud-thumbs")
    fun fileFor(ctx: Context, path: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(path.trim('/').toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        return File(dir(ctx), "$h.jpg")
    }
    fun noneFor(f: File) = File(f.parentFile, f.name.removeSuffix(".jpg") + ".none")
}

/**
 * Le cose che la lista chiede all'app che la ospita (telefono o PC): l'app le mette all'avvio (`App.onCreate`,
 * `Main.kt`). Senza: la stella nel file comune ([Stelle]), durate non seguite.
 */
interface OspiteLista {
    /** Una stella del cloud accesa ([key] «cloud:<percorso>»). */
    fun stella(ctx: Context, key: String) { Stelle(cartellaDati(ctx)).metti(listOf(key), true, conta = false) }
    /** Anteprime portate a un nome nuovo (vecchio → nuovo): chi tiene qualcosa per nome d'anteprima (le durate) segue. */
    fun anteprimeRinominate(ctx: Context, renamed: Map<String, String>) {}
    /** Una voce del cloud spostata ([CloudState.moved]): chi tiene qualcosa per percorso (i segni delle cartelle) segue. */
    fun spostato(ctx: Context, from: String, to: String) {}
}

object Ospite : OspiteLista {
    @Volatile var app: OspiteLista = object : OspiteLista {}
    override fun stella(ctx: Context, key: String) = app.stella(ctx, key)
    override fun anteprimeRinominate(ctx: Context, renamed: Map<String, String>) = app.anteprimeRinominate(ctx, renamed)
    override fun spostato(ctx: Context, from: String, to: String) = app.spostato(ctx, from, to)
}
