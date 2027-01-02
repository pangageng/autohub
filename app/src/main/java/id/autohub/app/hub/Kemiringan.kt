package id.autohub.app.hub

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Kemiringan jalan dan laju putar mobil dari sensor HP, diisi HubScreen dengan bacaan GPS yang sama dengan spedometer.
 * Sensor menyala selama GPS masih mengirim bacaan saat mobil berjalan, dan mati sendiri dua menit setelah berhenti. Dipakai di utas utama.
 */
object Kemiringan : SensorEventListener {
    private const val MATI_MS = 120_000L
    private val hitung = HitungMiring()
    private val utama = Handler(Looper.getMainLooper())
    private var sm: SensorManager? = null
    private var hidup = false
    private var giro = false
    private val mati = Runnable { hidup = false; sm?.unregisterListener(this); hitung.ulang() }

    fun catat(c: Context, l: Location) {
        if (!l.hasSpeed()) return
        if (l.speed > 2.5f || !hidup) { if (l.speed > 2.5f) { utama.removeCallbacks(mati); utama.postDelayed(mati, MATI_MS) } else return }
        if (!hidup) {
            val s = c.applicationContext.getSystemService(SensorManager::class.java) ?: return
            val g = s.getDefaultSensor(Sensor.TYPE_GRAVITY); val d = s.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            if (g == null || d == null) return
            sm = s; hidup = true
            s.registerListener(this, g, SensorManager.SENSOR_DELAY_UI); s.registerListener(this, d, SensorManager.SENSOR_DELAY_UI)
            s.getDefaultSensor(Sensor.TYPE_GYROSCOPE).let { giro = it != null; if (it != null) s.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
        val teliti = l.hasAltitude() && (!l.hasVerticalAccuracy() || l.verticalAccuracyMeters < 15f)
        hitung.lokasi(l.elapsedRealtimeNanos / 1e9, l.speed.toDouble(), if (teliti) l.altitude else Double.NaN)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY -> hitung.gravitasi(v[0], v[1], v[2], e.timestamp / 1e9)
            Sensor.TYPE_LINEAR_ACCELERATION -> hitung.dorongan(v[0], v[1], v[2])
            Sensor.TYPE_GYROSCOPE -> hitung.giro(v[0], v[1], v[2])
        }
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    /** Radian; hidung naik = positif. null = belum diketahui. */
    val tanjak get() = if (hidup) hitung.tanjak else null
    /** Radian; sisi kanan turun = positif. */
    val miring get() = if (hidup) hitung.miring else null
    /** rad/s, belok kiri = positif. null = HP tanpa giroskop. */
    val putar get() = if (hidup && giro) hitung.putar else null
}
