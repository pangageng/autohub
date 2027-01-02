package id.autohub.app.hub

import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** Pengelompokan tombol di layar Mobil. */
enum class Kelompok(val label: String) { PINTU("Pintu & kaca"), LAMPU("Lampu"), DALAM("Kabin"), JOK("Jok"), UDARA("AC & pijat"), DAYA("Charger"), MESIN("Kap & wiper"), JALAN("Di jalan") }

/**
 * Bagian mobil yang bisa ditampilkan mobil 3D. Kiri dan kanan dilihat dari kursi pengemudi (setir di kanan).
 * Angka = kamera yang memperlihatkan bagian itu: arah, tinggi, jarak, dan titik yang dilihat (x depan, y kiri, z atas).
 */
enum class Bagian(val label: String, val kelompok: Kelompok, val yaw: Float, val pitch: Float, val jarak: Float = 1f, val x: Float = 0f, val y: Float = 0f, val z: Float = .66f) {
    PINTU_DEPAN_KIRI("Depan kiri", Kelompok.PINTU, 60f, 16f), PINTU_DEPAN_KANAN("Depan kanan", Kelompok.PINTU, -60f, 16f),
    PINTU_BELAKANG_KIRI("Belakang kiri", Kelompok.PINTU, 60f, 16f), PINTU_BELAKANG_KANAN("Belakang kanan", Kelompok.PINTU, -60f, 16f),
    BAGASI("Bagasi", Kelompok.PINTU, 206f, 16f), SUNROOF("Sunroof", Kelompok.PINTU, 48f, 34f),
    SUNSHADE("Sunshade", Kelompok.PINTU, 62f, 64f, .95f, 0f, 0f, .8f),
    JENDELA_DEPAN_KIRI("Kaca depan kiri", Kelompok.PINTU, 64f, 12f, .85f, 0f, 0f, .8f), JENDELA_DEPAN_KANAN("Kaca depan kanan", Kelompok.PINTU, -64f, 12f, .85f, 0f, 0f, .8f),
    JENDELA_BELAKANG_KIRI("Kaca belakang kiri", Kelompok.PINTU, 76f, 12f, .85f, 0f, 0f, .8f), JENDELA_BELAKANG_KANAN("Kaca belakang kanan", Kelompok.PINTU, -76f, 12f, .85f, 0f, 0f, .8f),
    KUNCI("Kunci", Kelompok.PINTU, 62f, 14f, .8f, 0f, 0f, .75f), SPION_TERLIPAT("Lipat spion", Kelompok.PINTU, 34f, 12f, .7f, .6f, 0f, .85f),
    DRL("DRL", Kelompok.LAMPU, 26f, 9f, .9f), LAMPU("Lampu dekat", Kelompok.LAMPU, 30f, 14f), LAMPU_JAUH("Lampu jauh", Kelompok.LAMPU, 34f, 18f, 1.15f, .8f),
    MUNDUR("Lampu mundur", Kelompok.LAMPU, 156f, 12f, .9f), KABUT_BELAKANG("Foglamp belakang", Kelompok.LAMPU, 156f, 10f, .9f), REM("Rem", Kelompok.LAMPU, 150f, 12f),
    SEIN_KIRI("Sein kiri", Kelompok.LAMPU, 48f, 12f), SEIN_KANAN("Sein kanan", Kelompok.LAMPU, -48f, 12f),
    /** Dari mobil cukup isi SEIN_KIRI dan SEIN_KANAN bersamaan. */
    HAZARD("Hazard", Kelompok.LAMPU, 30f, 11f, .85f, .5f),
    LAMPU_KABIN("Lampu kabin", Kelompok.DALAM, -48f, 24f, .88f, -.05f, 0f, .8f), AMBIENT("Ambient light", Kelompok.DALAM, 152f, 26f, .88f, 0f, 0f, .8f),
    LAMPU_VISOR("Lampu sun visor", Kelompok.DALAM, 180f, 5f, .17f, .30f, .28f, 1.36f), LAYAR_DASBOR("Layar mobil", Kelompok.DALAM, 181f, 30f, .28f, .55f, -.18f, 1.02f),
    SPEAKER("16 speaker", Kelompok.DALAM, 42f, 34f, .85f, 0f, 0f, .8f),
    KURSI_PENGEMUDI("Pengemudi", Kelompok.DALAM, -42f, 24f, .88f, -.05f, 0f, .8f), KURSI_DEPAN("Depan kiri", Kelompok.DALAM, 42f, 24f, .88f, -.05f, 0f, .8f),
    KURSI_BELAKANG_KIRI("Belakang kiri", Kelompok.DALAM, 42f, 26f, .88f, -.05f, 0f, .8f), KURSI_BELAKANG_TENGAH("Belakang tengah", Kelompok.DALAM, 42f, 26f, .88f, -.05f, 0f, .8f),
    KURSI_BELAKANG_KANAN("Belakang kanan", Kelompok.DALAM, -42f, 26f, .88f, -.05f, 0f, .8f),
    SABUK_PENGEMUDI("Sabuk pengemudi", Kelompok.DALAM, -42f, 24f, .88f, -.05f, 0f, .8f), SABUK_DEPAN("Sabuk depan kiri", Kelompok.DALAM, 42f, 24f, .88f, -.05f, 0f, .8f),
    SABUK_BELAKANG_KIRI("Sabuk belakang kiri", Kelompok.DALAM, 42f, 26f, .88f, -.05f, 0f, .8f), SABUK_BELAKANG_TENGAH("Sabuk belakang tengah", Kelompok.DALAM, 42f, 26f, .88f, -.05f, 0f, .8f),
    SABUK_BELAKANG_KANAN("Sabuk belakang kanan", Kelompok.DALAM, -42f, 26f, .88f, -.05f, 0f, .8f),
    /** Posisi 0..1 lewat [StatusMobil.catatPosisi]: maju (0 paling belakang, .5 tengah, 1 paling depan) dan sandaran (0 tegak, 1 rebah). */
    JOK_PENGEMUDI_MAJU("Jok pengemudi", Kelompok.JOK, -72f, 16f, .86f, 0f, 0f, .75f), JOK_PENGEMUDI_SANDAR("Sandaran pengemudi", Kelompok.JOK, -72f, 16f, .86f, 0f, 0f, .75f),
    JOK_DEPAN_MAJU("Jok samping pengemudi", Kelompok.JOK, 72f, 16f, .86f, 0f, 0f, .75f), JOK_DEPAN_SANDAR("Sandaran samping pengemudi", Kelompok.JOK, 72f, 16f, .86f, 0f, 0f, .75f),
    LEG_REST("Leg rest", Kelompok.JOK, 66f, 18f, .7f, .2f, .2f, .75f),
    LIPAT_KIRI("Lipat baris 2 kiri", Kelompok.JOK, 128f, 30f, .88f, -.1f, 0f, .75f), LIPAT_KANAN("Lipat baris 2 kanan", Kelompok.JOK, -128f, 30f, .88f, -.1f, 0f, .75f),
    KAP_MESIN("Kap mesin", Kelompok.MESIN, 30f, 34f, .92f, .45f, 0f, .75f), KISI_UDARA("Active grille shutter", Kelompok.MESIN, 14f, 6f, .68f, 2.0f, 0f, .66f),
    /** aktif = bilah sedang menyapu; air sedang menyemprot. */
    WIPER("Wiper", Kelompok.MESIN, 20f, 26f, .7f, .8f, 0f, 1f), WASHER("Semprot air kaca", Kelompok.MESIN, 20f, 26f, .7f, .8f, 0f, 1f),
    /** AC: aktif = angin keluar ke arah itu. */
    AC_WAJAH("AC ke wajah", Kelompok.UDARA, 46f, 32f, .48f, .25f, 0f, .95f), AC_KAKI("AC ke kaki", Kelompok.UDARA, 62f, 12f, .42f, .40f, 0f, .55f), AC_BELAKANG("AC baris 2", Kelompok.UDARA, 52f, 30f, .46f, -.40f, 0f, .85f),
    DEFOG_DEPAN("Defogger depan", Kelompok.UDARA, 20f, 26f, .5f, .7f, 0f, 1.2f), DEFOG_BELAKANG("Defogger belakang", Kelompok.UDARA, 168f, 16f, .5f, -1.7f, 0f, 1.15f),
    VENTILASI_PENGEMUDI("Ventilasi pengemudi", Kelompok.UDARA, -52f, 26f, .42f, 0f, -.3f, .8f), VENTILASI_DEPAN("Ventilasi samping", Kelompok.UDARA, 52f, 26f, .42f, 0f, .3f, .8f),
    PIJAT_PENGEMUDI("Pijat pengemudi", Kelompok.UDARA, -52f, 26f, .42f, 0f, -.3f, .8f), PIJAT_DEPAN("Pijat samping", Kelompok.UDARA, 52f, 26f, .42f, 0f, .3f, .8f),
    /** aktif = roda itu sedang selip. EX5 berpenggerak roda depan. */
    SLIP_KIRI("Slip roda kiri", Kelompok.JALAN, 62f, 9f, .45f, 1.1f, .5f, .42f), SLIP_KANAN("Slip roda kanan", Kelompok.JALAN, -62f, 9f, .45f, 1.1f, -.5f, .42f),
    /** Hanya gambar: AutoHub tidak mengendalikan setir. Dari mobil lewat [StatusMobil.catatPosisi]: 0 belok kiri penuh, .5 lurus, 1 kanan penuh. */
    SETIR("Putar setir", Kelompok.JALAN, 24f, 32f, .8f, .5f, 0f, .5f),
    /** Peragaan saja: turunnya badan mobil dihitung dari perkiraan, tidak dibaca dari mobil. */
    BEBAN("Beban", Kelompok.JALAN, 82f, 7f, .8f, 0f, 0f, .55f),
    TUTUP_CHARGER("Tutup charger", Kelompok.DAYA, -58f, 14f, .8f, .5f, -.3f, .66f), COLOK_CCS2("Mengisi (CCS2)", Kelompok.DAYA, -58f, 14f, .8f, .5f, -.3f, .62f), COLOK_V2L("V2L", Kelompok.DAYA, -62f, 16f, .8f, .5f, -.3f, .60f);

    companion object {
        val KURSI = listOf(KURSI_PENGEMUDI, KURSI_DEPAN, KURSI_BELAKANG_KIRI, KURSI_BELAKANG_TENGAH, KURSI_BELAKANG_KANAN)
        val SABUK = listOf(SABUK_PENGEMUDI, SABUK_DEPAN, SABUK_BELAKANG_KIRI, SABUK_BELAKANG_TENGAH, SABUK_BELAKANG_KANAN)
    }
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

    /** aktif = terbuka (pintu, bagasi, sunroof, kaca, tutup charger), menyala (lampu, rem, sein), terisi (kursi), terpasang (sabuk, colokan), atau terkunci (KUNCI). null = tidak diketahui lagi. */
    fun catat(b: Bagian, aktif: Boolean?) {
        val lama = nyata(b)
        nyala[b.ordinal] = aktif == true
        pada[b.ordinal] = if (aktif == null) 0L else SystemClock.elapsedRealtime()
        if (lama != aktif) pendengar.forEach { it() }
    }

    private val posisi = FloatArray(Bagian.entries.size)
    /** Untuk jok: posisi 0..1. null = tidak diketahui lagi. */
    fun catatPosisi(b: Bagian, nilai: Float?) {
        val ubah = nilai != null && kotlin.math.abs(nilai - posisi[b.ordinal]) > .01f
        if (nilai != null) posisi[b.ordinal] = nilai.coerceIn(0f, 1f)
        val ada = nyata(b) != null
        pada[b.ordinal] = if (nilai == null) 0L else SystemClock.elapsedRealtime()
        if (ubah || ada != (nilai != null)) pendengar.forEach { it() }
    }
    fun nyataPosisi(b: Bagian): Float? = if (nyata(b) == null) null else posisi[b.ordinal]

    /** Dipanggil saat sumbernya terputus. */
    fun lupakan() { pada.fill(0L); pendengar.forEach { it() } }

    /** null = tidak ada data dari mobil. */
    fun nyata(b: Bagian): Boolean? =
        if (pada[b.ordinal] == 0L || SystemClock.elapsedRealtime() - pada[b.ordinal] > BASI_MS) null else nyala[b.ordinal]
}
