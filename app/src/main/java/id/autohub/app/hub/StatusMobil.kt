package id.autohub.app.hub

import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** Bagian mobil yang bisa ditampilkan mobil 3D. Kiri dan kanan dilihat dari kursi pengemudi. */
enum class Bagian(val label: String) {
    PINTU_DEPAN_KIRI("Depan kiri"), PINTU_DEPAN_KANAN("Depan kanan"), PINTU_BELAKANG_KIRI("Belakang kiri"), PINTU_BELAKANG_KANAN("Belakang kanan"),
    BAGASI("Bagasi"), SUNROOF("Sunroof"), LAMPU("Lampu"), REM("Rem"), SEIN_KIRI("Sein kiri"), SEIN_KANAN("Sein kanan")
}

/**
 * Keadaan nyata bagian mobil, terpisah dari sumbernya. Android Auto tidak memberikannya, jadi kosong sampai ada sumber
 * lain (misalnya OBD Bluetooth) yang mengisi lewat [catat]. Isi hanya dengan data yang benar-benar dibaca dari mobil:
 * yang ada di sini ditampilkan sebagai keadaan sungguhan. Dipakai di utas utama.
 */
object StatusMobil {
    /** Sumber harus mengirim ulang sebelum selang ini habis, walau keadaannya tidak berubah. */
    private const val BASI_MS = 15_000L
    private val nyala = BooleanArray(Bagian.entries.size)
    private val pada = LongArray(Bagian.entries.size)
    val pendengar = CopyOnWriteArrayList<() -> Unit>()

    /** aktif = terbuka (pintu, bagasi, sunroof) atau menyala (lampu, rem, sein). null = tidak diketahui lagi. */
    fun catat(b: Bagian, aktif: Boolean?) {
        val lama = nyata(b)
        nyala[b.ordinal] = aktif == true
        pada[b.ordinal] = if (aktif == null) 0L else SystemClock.elapsedRealtime()
        if (lama != aktif) pendengar.forEach { it() }
    }

    /** Dipanggil saat sumbernya terputus. */
    fun lupakan() { pada.fill(0L); pendengar.forEach { it() } }

    /** null = tidak ada data dari mobil. */
    fun nyata(b: Bagian): Boolean? =
        if (pada[b.ordinal] == 0L || SystemClock.elapsedRealtime() - pada[b.ordinal] > BASI_MS) null else nyala[b.ordinal]
}
