package id.autohub.app.ruang

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import kotlin.math.hypot

/**
 * Ketukan panjang untuk kemudi, gas, dan rem. Layar mobil (Dashboard) hanya mengirim ketukan sesaat, jadi tiap ketukan
 * menekan satu jari selama [LAMA] ms. Mengetuk lagi di dekatnya sebelum habis = tetap ditahan; mengetuk di tempat lain =
 * jari tambahan. Tidak ada jari yang bisa tertinggal menempel.
 */
class JariTahan(private val kirim: (MotionEvent) -> Unit) {
    private class Jari(val id: Int, var x: Float, var y: Float, var sampai: Long)
    private val jari = ArrayList<Jari>()
    private val handler = Handler(Looper.getMainLooper())
    private var turun = 0L
    private val periksa = Runnable { angkatYangHabis() }

    fun ketuk(x: Float, y: Float, dekat: Float) {
        val kini = SystemClock.uptimeMillis()
        val ada = jari.firstOrNull { hypot(it.x - x, it.y - y) < dekat }
        if (ada != null) ada.sampai = kini + LAMA
        else if (jari.size < 5) {
            val id = (0..9).first { n -> jari.none { it.id == n } }
            jari += Jari(id, x, y, kini + LAMA)
            if (jari.size == 1) { turun = kini; kirim(MotionEvent.ACTION_DOWN, 0) }
            else kirim(MotionEvent.ACTION_POINTER_DOWN, jari.size - 1)
        }
        jadwalkan()
    }

    /** Menggerakkan jari terakhir yang masih menekan; false bila tidak ada. */
    fun geser(dx: Float, dy: Float): Boolean {
        val j = jari.lastOrNull() ?: return false
        j.x += dx; j.y += dy; j.sampai = SystemClock.uptimeMillis() + LAMA
        kirim(MotionEvent.ACTION_MOVE, 0)
        jadwalkan()
        return true
    }

    fun lepasSemua() { jari.forEach { it.sampai = 0 }; angkatYangHabis() }

    private fun angkatYangHabis() {
        val kini = SystemClock.uptimeMillis()
        while (true) {
            val i = jari.indexOfFirst { it.sampai <= kini }
            if (i < 0) break
            kirim(if (jari.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, i)
            jari.removeAt(i)
        }
        jadwalkan()
    }

    private fun jadwalkan() {
        handler.removeCallbacks(periksa)
        jari.minOfOrNull { it.sampai }?.let { handler.postAtTime(periksa, it) }
    }

    private fun kirim(aksi: Int, indeks: Int) {
        val sifat = Array(jari.size) { MotionEvent.PointerProperties().apply { id = jari[it].id; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val titik = Array(jari.size) { MotionEvent.PointerCoords().apply { x = jari[it].x; y = jari[it].y; pressure = 1f; size = 1f } }
        kirim(MotionEvent.obtain(turun, SystemClock.uptimeMillis(), aksi or (indeks shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), jari.size, sifat, titik,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0))
    }

    private companion object { const val LAMA = 600L }
}
