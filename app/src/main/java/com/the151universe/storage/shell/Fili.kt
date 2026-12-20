package com.the151universe.storage

import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * In coda solo se l'esecutore è ancora vivo. Dopo destroy/onDestroy gli esecutori dei posti sono chiusi
 * (shutdownNow) e un `execute` nudo cade con RejectedExecutionException: è il crash #cr06 (telefono, 0.10.84,
 * 06/12 23:19 — un lavoro del cloud finito dopo la chiusura richiamava load → loadVirtual → quick.execute).
 * Un lavoro rifiutato muore in silenzio: l'app sta chiudendo, non serve più a nessuno.
 */
fun ExecutorService.lavora(block: Runnable) {
    if (isShutdown) return
    try { execute(block) } catch (_: RejectedExecutionException) {}
}
