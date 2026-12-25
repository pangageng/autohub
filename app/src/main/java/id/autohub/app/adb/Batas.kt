package id.autohub.app.adb

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Menjalankan sesuatu yang bisa macet selamanya (sambungan ADB, proses shell) dengan batas waktu. */
object Batas {
    private val pekerja = Executors.newCachedThreadPool { r -> Thread(r, "batas").apply { isDaemon = true } }

    /** Melempar IOException bila lewat [detik]; pekerjaannya disela dan ditinggalkan. */
    fun <T> tunggu(detik: Long, apa: String, kerja: () -> T): T {
        val f = pekerja.submit(java.util.concurrent.Callable { kerja() })
        try {
            return f.get(detik, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            f.cancel(true)
            throw IOException("$apa tidak menjawab dalam $detik detik")
        } catch (e: InterruptedException) {
            f.cancel(true); throw e
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}
