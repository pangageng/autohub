package id.autohub.app.ruang

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Layar ruang punya fokus sendiri, supaya game tidak berhenti saat HP dipakai. Akibatnya, setelah layar HP dipakai,
 * aplikasi di ruang tidak pernah melapor lagi ke layanan keyboard, dan permintaan keyboardnya ditolak Android
 * (PHASE_SERVER_CLIENT_FOCUSED) sampai jendelanya diganti. Di sini fokusnya dipinjam sekejap oleh jendela 1 piksel di
 * layar ruang lalu dikembalikan, sehingga aplikasinya melapor lagi.
 */
object FokusRuang {
    private val utama = Handler(Looper.getMainLooper())

    /** Dipanggil di benang belakang; selesai dalam kira-kira 0,5 detik. */
    fun segarkan(c: Context, idLayar: Int) {
        val mulai = SystemClock.uptimeMillis()
        val app = c.applicationContext
        if (!Settings.canDrawOverlays(app)) RuangLink.perintah("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
        val dapat = CountDownLatch(1)
        val lepas = CountDownLatch(1)
        var pelepas: (() -> Unit)? = null
        utama.post {
            try {
                val layar = app.getSystemService(DisplayManager::class.java).getDisplay(idLayar) ?: throw IllegalStateException("layar $idLayar tidak ada")
                val jenis = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                val konteks = app.createDisplayContext(layar).let { if (Build.VERSION.SDK_INT >= 30) it.createWindowContext(jenis, null) else it }
                val wm = konteks.getSystemService(WindowManager::class.java)
                val v = object : View(konteks) {
                    override fun onWindowFocusChanged(fokus: Boolean) { if (fokus) dapat.countDown() }
                }
                wm.addView(v, WindowManager.LayoutParams(1, 1, jenis, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT)
                    .apply { gravity = Gravity.TOP or Gravity.START })
                pelepas = { wm.removeViewImmediate(v) }
            } catch (t: Throwable) { Log.w("AutoHub", "RUANG fokus: $t"); dapat.countDown() }
        }
        val ok = dapat.await(400, TimeUnit.MILLISECONDS)
        utama.post { try { pelepas?.invoke() } catch (t: Throwable) { Log.w("AutoHub", "RUANG fokus: $t") }; lepas.countDown() }
        lepas.await(400, TimeUnit.MILLISECONDS)
        Thread.sleep(400) // aplikasinya melapor lagi, lalu keyboardnya pindah ke layar ruang; terlalu cepat = permintaannya hilang
        Log.i("AutoHub", "RUANG fokus disegarkan: $ok (${SystemClock.uptimeMillis() - mulai} ms)")
    }
}
