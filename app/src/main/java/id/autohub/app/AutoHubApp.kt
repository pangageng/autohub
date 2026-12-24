package id.autohub.app

import android.app.Application
import android.util.Log
import org.conscrypt.Conscrypt
import java.security.Security

class AutoHubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Conscrypt versi sendiri dipakai untuk pairing TLS ADB (tanpa API tersembunyi)
        try {
            Security.insertProviderAt(Conscrypt.newProvider(), 1)
        } catch (t: Throwable) {
            Log.w(TAG, "Conscrypt gagal dimuat", t)
        }
        // Ikon Mirroring di Android Auto sesuai pilihan (menyala lagi bila sempat mati dari versi lama)
        try { id.autohub.app.car.MirrorIcons.apply(this) } catch (t: Throwable) { Log.w(TAG, "ikon Mirroring", t) }
        // Catat crash ke file agar bisa dikirim saat uji
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val f = java.io.File(getExternalFilesDir(null), "crash.txt")
                f.appendText("${java.util.Date()}\n${Log.getStackTraceString(error)}\n\n")
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val TAG = "AutoHub"
    }
}
