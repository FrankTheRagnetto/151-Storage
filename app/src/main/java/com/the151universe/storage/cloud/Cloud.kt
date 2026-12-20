package com.the151universe.storage

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec


/** Il cloud collegato: tipo, indirizzo, utente (in chiaro) e password (cifrata col portachiavi di Android). */
object Clouds {
    private const val TAG = "151Storage"
    private const val PREFS = "cloud"
    const val KIND_WEBDAV = "webdav"
    /** Proton Drive: niente API pubblica (ricerca del 07/10/2026). Si passa dall'app ufficiale: apri e carica. */
    const val KIND_PROTON = "proton"
    const val PROTON_PACKAGE = "me.proton.android.drive"
    /** Un server SFTP con una chiave SSH. L'indirizzo è «sftp://host:porta/base». */
    const val KIND_SFTP = "sftp"

    data class Account(val kind: String, val url: String, val user: String, val label: String)

    @Volatile private var cached: Pair<Account, CloudDrive>? = null

    fun account(ctx: Context): Account? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val kind = p.getString("kind", null) ?: return null
        return Account(kind, p.getString("url", "")!!, p.getString("user", "")!!, p.getString("label", "")!!)
    }

    fun drive(ctx: Context): CloudDrive? {
        val a = account(ctx) ?: return null
        cached?.let { if (it.first == a) return it.second }
        val d = build(ctx, a) ?: return null
        cached = a to d
        return d
    }

    /** Un collegamento tutto suo, fuori dal mucchio comune: i caricamenti ne aprono più d'uno insieme. */
    fun freshDrive(ctx: Context): CloudDrive? = account(ctx)?.let { build(ctx, it) }

    private fun build(ctx: Context, a: Account): CloudDrive? {
        return when (a.kind) {
            KIND_WEBDAV -> WebDav(a.url, a.user, Secret.get(ctx) ?: "", a.label)
            KIND_SFTP -> {
                val j = try { org.json.JSONObject(Secret.get(ctx) ?: return null) } catch (_: Exception) { return null }
                val u = Uri.parse(a.url)
                SftpDrive(u.host ?: return null, if (u.port > 0) u.port else 22, a.user, (u.path ?: "").trim('/'),
                    j.getString("key"), j.getString("known"), a.label)
            }
            else -> null // Proton: nessun «drive» da sfogliare, solo l'app ufficiale
        }
    }

    fun saveWebDav(ctx: Context, url: String, user: String, password: String) {
        Secret.put(ctx, password)
        val host = try { Uri.parse(url).host.orEmpty() } catch (_: Exception) { "" }
        val label = "$host · $user"
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
            .putString("kind", KIND_WEBDAV).putString("url", url).putString("user", user).putString("label", label).apply()
        cached = null
        ThumbService.start(ctx) // cloud appena collegato: si comincia subito
    }

    /** La chiave e l'impronta del server si salvano cifrate (portachiavi di Android), come la password del WebDAV. */
    fun saveSftp(ctx: Context, host: String, port: Int, user: String, base: String, key: String, known: String, label: String) {
        Secret.put(ctx, org.json.JSONObject().put("key", key).put("known", known).toString())
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
            .putString("kind", KIND_SFTP).putString("url", "sftp://$host:$port/${base.trim('/')}").putString("user", user)
            .putString("label", label).apply()
        cached = null
        Log.i(TAG, "cloud collegato con la chiave")
        ThumbService.start(ctx)
    }

    fun saveProton(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
            .putString("kind", KIND_PROTON).putString("label", "Proton Drive").apply()
        Secret.clear(ctx)
        cached = null
    }

    /** Scollega: via indirizzo e password dal telefono. I file sul cloud non si toccano. */
    fun forget(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        Secret.clear(ctx)
        cached = null
        File(ctx.cacheDir, "cthumb").deleteRecursively() // anteprime vecchie (fino alla 0.6.0)
        CloudThumbs.clear(ctx)
        File(ctx.cacheDir, "cloud").deleteRecursively()
        Log.i(TAG, "cloud scollegato")
    }

    /** Cartelle d'arrivo predefinite (cambiabili nel foglietto «Carica»). */
    fun destinations(ctx: Context): JSONObject = JSONObject(
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("dest", null) ?: "{}"
    )

    fun setDestination(ctx: Context, key: String, value: String) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val j = destinations(ctx).put(key, value)
        p.edit().putString("dest", j.toString()).apply()
    }
}

/**
 * La password del cloud, cifrata con una chiave AES che non esce mai dal portachiavi di Android
 * (AndroidKeyStore). Nel file delle preferenze c'è solo il testo cifrato: un backup o una copia
 * dei dati dell'app non la rivela. Il backup dell'app è comunque spento (manifest).
 */
object Secret {
    private const val ALIAS = "cloud-secret"
    private const val PREFS = "cloud-secret"

    private fun key(): SecretKey = keyFor(ALIAS)

    /** Una chiave AES del portachiavi di Android, creata la prima volta (per la password del cloud). */
    fun keyFor(alias: String): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun put(ctx: Context, value: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val enc = c.doFinal(value.toByteArray(Charsets.UTF_8))
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
            .putString("v", Base64.encodeToString(enc, Base64.NO_WRAP)).apply()
    }

    fun get(ctx: Context): String? = try {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val iv = Base64.decode(p.getString("iv", null) ?: return null, Base64.NO_WRAP)
        val v = Base64.decode(p.getString("v", null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(c.doFinal(v), Charsets.UTF_8)
    } catch (e: Exception) {
        Log.w("151Storage", "password del cloud illeggibile", e)
        null
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        try { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) } catch (_: Exception) {}
    }
}

/**
 * I file del cloud portati sul telefono per aprirli: una copia in cache (`cache/cloud/<impronta>/<nome>`), o quella
 * «Sul telefono» se c'è. Un download si guadagna il nome: `.part`, dimensione controllata, poi rename.
 * Usato da Cloud (elenco e griglia) e dal visore (foto del cloud che si sfogliano).
 */
object CloudFiles {
    fun localFor(ctx: Context, e: CloudEntry): File {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest((e.path + e.size + e.mtime).toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)
        return File(File(ctx.cacheDir, "cloud/$h"), e.name)
    }

    /** Il file già pronto sul telefono, se c'è (copia «Sul telefono» o cache intera). */
    fun ready(ctx: Context, e: CloudEntry): File? =
        Offline.copyOf(ctx, e) ?: localFor(ctx, e).takeIf { it.isFile && (e.size < 0 || it.length() == e.size) }

    /** Scarica (se serve) e torna il file, o lancia CloudException/IOException con un messaggio da mostrare. */
    fun fetch(ctx: Context, drive: CloudDrive, e: CloudEntry, progress: (Int) -> Unit = {}): File {
        ready(ctx, e)?.let { return it }
        val f = localFor(ctx, e)
        // lo stesso file chiesto due volte insieme (il visore che prepara la vicina E la pagina che la mostra, o A
        // che salta subito lì) scriveva nello stesso «.part»: una delle due finiva «arrived incomplete» / «can't be
        // written» e la pagina diceva «Can't show this photo» (visto sul telefono di prova anche nella 0.10.77). Ora la seconda
        // aspetta la prima e prende il file già arrivato: un download solo.
        return synchronized(inArrivo.computeIfAbsent(f.path) { Any() }) {
            ready(ctx, e) ?: scarica(drive, e, f, progress)
        }
    }
    /** Un lucchetto per file (restano: un oggetto vuoto per foto aperta, niente di più). */
    private val inArrivo = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** Lo scarico unico ([Scarica.file]): la data solo se la voce ce l'ha, mai chiesta. */
    private fun scarica(drive: CloudDrive, e: CloudEntry, f: File, progress: (Int) -> Unit): File =
        f.also { Scarica.file(drive, e, it, progress, chiediData = false) }
}
