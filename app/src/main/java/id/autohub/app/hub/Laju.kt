package id.autohub.app.hub

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Kecepatan mobil dan catatan perjalanan untuk spedometer di layar utama. Diisi HubScreen dari bacaan yang sama dengan
 * kunci video (data mobil, atau GPS HP). Semua dipakai di utas utama.
 */
object Laju {
    enum class Sumber(val label: String) { MOBIL("data mobil"), GPS("GPS HP") }

    private const val BASI_MS = 8_000L
    /** Jeda sepanjang ini dianggap perjalanan baru. */
    private const val PERJALANAN_BARU_MS = 2 * 3600_000L
    /** Di bawah ini GPS mobil yang diam sering bergoyang, jadi tidak dihitung sebagai jarak. */
    private const val GERAK_KMH = 2f

    private var kmh = 0f
    private var pada = 0L
    private var sumber = Sumber.GPS
    private var dimuat = false
    private var disimpanPada = 0L
    var meter = 0.0; private set
    var jalanMs = 0L; private set
    val pendengar = CopyOnWriteArrayList<() -> Unit>()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("perjalanan", Context.MODE_PRIVATE)

    fun muat(c: Context) {
        if (dimuat) return
        dimuat = true
        val p = prefs(c)
        if (abs(System.currentTimeMillis() - p.getLong("pada", 0)) < PERJALANAN_BARU_MS) {
            meter = p.getFloat("meter", 0f).toDouble(); jalanMs = p.getLong("jalan", 0)
        }
    }

    fun catat(c: Context, kecepatan: Float, dari: Sumber) {
        if (!kecepatan.isFinite()) return
        muat(c)
        val kini = SystemClock.elapsedRealtime()
        val jeda = kini - pada
        if (pada > 0 && jeda > PERJALANAN_BARU_MS) { meter = 0.0; jalanMs = 0 }
        val baru = abs(kecepatan) // mundur dilaporkan negatif
        // Hanya mobil yang pernah mengirim angka negatif yang dianggap memberi tahu gigi mundur
        if (dari == Sumber.MOBIL) { if (kecepatan < -0.5f) StatusMobil.catat(Bagian.MUNDUR, true) else if (StatusMobil.nyata(Bagian.MUNDUR) == true) StatusMobil.catat(Bagian.MUNDUR, null) }
        // Jarak = rata-rata dua bacaan x selang waktunya; selang yang terlalu panjang (sinyal hilang) tidak ditebak
        if (pada > 0 && jeda in 1..5_000 && (baru + kmh) / 2 >= GERAK_KMH) {
            meter += (baru + kmh) / 2 / 3.6 * jeda / 1000.0
            jalanMs += jeda
        }
        kmh = baru; sumber = dari; pada = kini
        if (kini - disimpanPada > 15_000) simpan(c)
        pendengar.forEach { it() }
    }

    fun simpan(c: Context) {
        if (!dimuat) return
        disimpanPada = SystemClock.elapsedRealtime()
        prefs(c).edit().putFloat("meter", meter.toFloat()).putLong("jalan", jalanMs).putLong("pada", System.currentTimeMillis()).apply()
    }

    fun nolkan(c: Context) {
        muat(c)
        meter = 0.0; jalanMs = 0; simpan(c); pendengar.forEach { it() }
    }

    /** null = tidak ada bacaan baru. Mobil yang diam boleh tidak mengirim bacaan berulang, jadi nol dari mobil tetap berlaku. */
    fun sekarang(): Float? = when {
        pada == 0L -> null
        SystemClock.elapsedRealtime() - pada <= BASI_MS -> kmh
        sumber == Sumber.MOBIL && kmh < 1f -> kmh
        else -> null
    }

    fun keterangan(c: Context, diMobil: Boolean): String = when {
        sekarang() != null -> sumber.label
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED -> "Izinkan lokasi di HP"
        !diMobil && pada == 0L -> "Aktif saat tersambung ke mobil"
        else -> "Mencari sinyal GPS"
    }

    fun rataRata(): Int = if (jalanMs < 60_000) 0 else (meter / 1000 / (jalanMs / 3_600_000.0)).toInt()
}
