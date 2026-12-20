package com.the151universe.storage

import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.concurrent.Executors

/**
 * #so05 «Fix date» del telefono, uguale a quello del PC (`Dialoghi.kt` SistemaData): la data che ogni vista mostra
 * ([LeggeData]) e da dove viene; «Change» la sceglie (giorno, poi ora); «Undo last fix» la rimette.
 * Cloud: nel registro comune ([RegistroDate]), subito su ogni apparecchio; il file lassù non si tocca.
 * Telefono: dentro la foto se si può senza toccare un pixel ([ExifData]), sempre nel registro. La copia di un file del
 * cloud nel Sorter: registro (sale subito) e orologio (sale col giro di sottofondo del Sorter).
 */
object SistemaData {
    private val io = Executors.newSingleThreadExecutor()

    fun mostra(act: Activity, nome: String, cloud: CloudEntry?, file: File?, altroDentro: Long, ripiego: Long, fatto: () -> Unit) {
        val reg = RegistroDate.attivo ?: return
        io.execute {
            val el = try { cloud?.let { CloudList.eletta(act, it) } ?: file?.let { LeggeData.di(it, altroDentro = altroDentro) } } catch (_: Exception) { null }
            val chiave = cloud?.let { CorreggiData.chiaveCloud(it.path) } ?: file?.let { LeggeData.chiaveDi(it) } ?: return@execute
            act.runOnUiThread {
                if (act.isDestroyed) return@runOnUiThread
                val testo = if (el == null) "No date found." else "Shown everywhere as " + (if (el.oraVera) Dates.withTime(el.ms) else Dates.short(el.ms)) + " — " + el.fonte.parole + "."
                val d = MaterialAlertDialogBuilder(act).setTitle("Fix the date").setMessage(nome + "\n\n" + testo + "\n\n" +
                        if (cloud != null || chiave.startsWith(Chiavi.CLOUD)) "Every device sees the new date right away. The file in the cloud is not touched." else "Written inside the photo when that can be done without touching it.")
                    .setPositiveButton("Change") { _, _ -> scegli(act, nome, el?.ms ?: ripiego) { ms -> applica(act, file, chiave, fatto) {
                        if (cloud != null) CorreggiData.cloud(Clouds.drive(act) ?: throw java.io.IOException("No cloud"), reg, cloud, ms, el?.ms) else CorreggiData.locale(file!!, ms, el?.ms, reg) } } }
                    .setNegativeButton(R.string.cancel, null)
                if (reg.data(chiave) != null) d.setNeutralButton("Undo last fix") { _, _ -> applica(act, file, chiave, fatto) {
                    if (cloud != null) CorreggiData.annullaCloud(Clouds.drive(act) ?: throw java.io.IOException("No cloud"), reg, cloud, el?.ms) else CorreggiData.annullaLocale(file!!, el?.ms, reg) } }
                d.show()
            }
        }
    }

    /** Il giorno (calendario), poi l'ora: l'ora del posto, mai UTC. */
    private fun scegli(act: Activity, nome: String, da: Long, fatto: (Long) -> Unit) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = if (da > 0) da else System.currentTimeMillis() }
        android.app.DatePickerDialog(act, { _, y, mo, g ->
            android.app.TimePickerDialog(act, { _, h, mi ->
                fatto(java.util.Calendar.getInstance().apply { clear(); set(y, mo, g, h, mi, 0) }.timeInMillis)
            }, c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(act)).show()
        }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis() + 86_400_000L
            setTitle(nome)
        }.show()
    }

    private fun applica(act: Activity, file: File?, chiave: String, fatto: () -> Unit, lavoro: () -> CorreggiData.Esito) {
        io.execute {
            val r = try { lavoro() } catch (e: Exception) { CorreggiData.Esito(false, Parole.vista(e)) }
            // la galleria di sistema rilegge la foto (la data dentro è cambiata)
            if (r.ok && file != null) try { android.media.MediaScannerConnection.scanFile(act, arrayOf(file.path), null, null) } catch (_: Exception) {}
            if (r.ok && file != null) com.the151universe.storage.sort.Date.dimentica(file)
            // la copia di un file del cloud (Sorter): la data sale nel registro adesso
            if (r.ok && file != null && chiave.startsWith(Chiavi.CLOUD)) try { Clouds.drive(act)?.let { RegistroDate.attivo?.allinea(it) } } catch (_: Exception) {}
            act.runOnUiThread { if (!act.isDestroyed) { Ask.toast(act, r.messaggio); fatto() } }
        }
    }
}
