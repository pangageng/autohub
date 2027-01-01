package id.autohub.app.obd

/** Satu kode yang dicoba. arti = null bila jawabannya tidak dikenal; jawaban mentahnya tetap ditampilkan. */
class KodeBodi(val kode: String, val label: String, val arti: (IntArray) -> String?)

/** hex kosong = tidak dijawab atau ditolak mobil. */
class HasilBodi(val label: String, val alamat: String, val kode: String, val hex: String, val arti: String?)

/**
 * Daftar pendek kode pintu, kunci, jendela, lampu, dan colokan dari mobil segrup Geely (Polestar 4), dari
 * kylegordon/polestar4-doip (lisensi MIT, hak cipta 2026 Kyle Gordon). Belum terbukti di EX5, jadi hanya dicoba lewat
 * tombol "Cari data bodi", saat parkir, dan hasilnya belum dipakai mobil 3D.
 *
 * Yang sengaja tidak ada di sini: komputer airbag, rem, setir, dan bantuan mengemudi. Di Polestar 4, dua kode baca di
 * komputer bantuan mengemudi membuatnya hilang dari jaringan. Jangan menambah alamat itu dan jangan memindai sembarang.
 */
object DaftarBodi {
    private fun pilih(vararg p: Pair<String, String>): (IntArray) -> String? { val m = p.toMap(); return { m[hex(it)] } }
    fun hex(b: IntArray) = b.joinToString("") { "%02X".format(it) }

    private val TERBUKA = listOf(0x20 to "pintu pengemudi", 0x10 to "pintu depan kiri", 0x04 to "pintu belakang kiri", 0x08 to "pintu belakang kanan", 0x01 to "bagasi", 0x80 to "kap mesin")
    private val JENDELA = pilih("2E00" to "tertutup", "1F00" to "terbuka penuh", "0E00" to "terbuka sebagian", "0F00" to "terbuka sebagian")
    private val KUNCI = pilih("01" to "terkunci", "03" to "terkunci", "02" to "tidak terkunci")
    private val SPION = pilih("02" to "terbuka", "01" to "terlipat", "00" to "bergerak")

    private val BODI = listOf(
        KodeBodi("42F2", "Pintu, bagasi, kap") { b -> if (b.size != 1) null else TERBUKA.filter { b[0] and it.first != 0 }.joinToString { it.second }.let { if (it.isEmpty()) "semua tertutup" else "$it terbuka" } },
        KodeBodi("EFF5", "Tutup charger", pilih("C0" to "tertutup", "40" to "terbuka")),
        KodeBodi("421B", "Sein", pilih("00000000" to "mati", "FF00FF00" to "kiri", "00FF00FF" to "kanan", "FFFFFFFF" to "hazard")),
        KodeBodi("4223", "Lampu rem", pilih("000000" to "mati", "FFFF01" to "menyala")),
        KodeBodi("4224", "Lampu mundur", pilih("00" to "mati", "FF" to "menyala")),
        KodeBodi("42E7", "Lampu depan", pilih("00" to "mati", "40" to "dekat", "50" to "jauh")),
        KodeBodi("421C", "Foglamp belakang", pilih("00000000" to "mati", "0000FFFF" to "menyala")),
        KodeBodi("4218", "Wiper", pilih("00" to "mati", "20" to "tombol ditekan", "40" to "otomatis", "60" to "sekali", "80" to "tiga kali")),
        KodeBodi("420A", "Semprotan air", pilih("40" to "mati", "80" to "menyemprot")),
        KodeBodi("41E9", "Semprotan air (2)", pilih("00" to "mati", "40" to "menyemprot")),
    )
    private fun depan(sisi: String) = listOf(KodeBodi("4054", "Kunci depan $sisi", KUNCI), KodeBodi("4047", "Kaca depan $sisi", JENDELA), KodeBodi("4053", "Spion $sisi", SPION))
    private fun belakang(sisi: String) = listOf(KodeBodi("4056", "Kunci belakang $sisi", KUNCI), KodeBodi("4048", "Kaca belakang $sisi", JENDELA))

    /**
     * Alamat komputer dan kodenya. Alamat kedua hanya dicoba bila yang pertama tidak menjawab sama sekali: komputer bodi
     * EX5 EM-i beralamat 1D01 (nook-scheel/ex5-em-i-firmware-re), Polestar 4 1A01.
     */
    val KOMPUTER: List<Pair<List<String>, List<KodeBodi>>> = listOf(
        listOf("1A01", "1D01") to BODI,
        listOf("1A12") to depan("kanan"), listOf("1A13") to depan("kiri"),
        listOf("1A21") to belakang("kiri"), listOf("1A22") to belakang("kanan"),
        listOf("1650") to listOf(KodeBodi("EE31", "Colokan charger", pilih("00" to "tidak ada kabel", "01" to "kabel terpasang", "02" to "dijeda", "03" to "mengisi"))),
    )

    /** Alamat jawaban mengikuti alamat tanya; aturan ini cocok dengan semua komputer yang sudah terbukti (1635, 1650). */
    fun arah(alamat: String): List<String> =
        GeelyEx5.arah(alamat, "%08X".format(0x1EC02E80 + ((alamat.toInt(16) - 0x1601) shl 13)))
}
