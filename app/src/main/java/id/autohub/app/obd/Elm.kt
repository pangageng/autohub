package id.autohub.app.obd

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Besaran yang bisa dibaca. cepat = ditanyakan terus; yang lain berubah lambat dan ditanyakan sesekali. */
enum class Besaran(val label: String, val satuan: String, val desimal: Int, val cepat: Boolean = false) {
    BATERAI("Baterai mobil", "%", 1),
    DAYA("Daya baterai", "kW", 1, true),
    KECEPATAN("Kecepatan (OBD)", "km/j", 0, true),
    PUTARAN("Putaran mesin", "rpm", 0, true),
    BAHAN_BAKAR("Bahan bakar", "%", 0),
    TEGANGAN("Tegangan baterai", "V", 1, true),
    ARUS("Arus baterai", "A", 1, true),
    KESEHATAN("Kesehatan baterai", "%", 1),
    AKI("Aki 12 volt", "V", 1),
    ODOMETER("Odometer", "km", 0),
    SUHU_LUAR("Suhu luar", "°C", 0),
    SUHU_PENDINGIN("Suhu pendingin mesin", "°C", 0),
    SEL_TINGGI("Sel tertinggi", "V", 3),
    SEL_RENDAH("Sel terendah", "V", 3),
    SEL_SELISIH("Selisih sel", "mV", 0),
    BATAS_ISI("Batas daya isi", "kW", 1),
    BATAS_PAKAI("Batas daya pakai", "kW", 1),
    SUHU_CHARGER("Suhu charger mobil", "°C", 0),
    SUHU_DCDC("Suhu pengisi aki", "°C", 0),
    TEGANGAN_DCDC("Tegangan pengisi aki", "V", 1),
    ARUS_DCDC("Arus pengisi aki", "A", 1),
}

/** Satu permintaan baca ke mobil dan cara mengartikan jawabannya (byte sesudah kode permintaan). */
class Sensor(val perintah: String, val panjang: Int, val isi: List<Besaran>, val arti: (IntArray) -> List<Double?>) {
    val cepat = isi.any { it.cepat }
}

/** Komputer mobil yang ditanya, dengan perintah AT untuk mengarahkan alat OBD ke sana. */
class Ecu(val nama: String, val siapkan: List<String>, val sensor: List<Sensor>)

private fun u(b: IntArray, dari: Int = 0, n: Int = 2): Long { var v = 0L; for (i in dari until dari + n) v = (v shl 8) or b[i].toLong(); return v }
private fun suhu(v: Int): Double? = if (v == 0xFF) null else v - 40.0
private fun satu(p: String, n: Int, b: Besaran, arti: (IntArray) -> Double?) = Sensor(p, n, listOf(b)) { listOf(arti(it)) }

/**
 * Kode baca Geely EX5, dari proyek aciseau/geely-ex5-obd-mqtt-gateway (lisensi MIT, hak cipta 2026 aciseau),
 * yang mencobanya di EX5 pasar Australia. Mobil dengan perangkat lunak lain bisa menjawab berbeda, jadi nilai di luar
 * batas wajar dibuang ([wajar]). Kode pintu dan lampu yang belum terbukti ada di [DaftarBodi].
 */
object GeelyEx5 {
    fun arah(ecu: String, jawab: String) = listOf("ATAR", "ATCP18", "ATSP7", "ATSHD0$ecu", "ATCP1D", "ATCRA$jawab")

    val BATERAI = Ecu("baterai", arah("1635", "1EC6AE80"), listOf(
        satu("224802", 2, Besaran.ARUS) { (u(it) - 0x4000) / 10.0 },
        satu("224803", 2, Besaran.TEGANGAN) { u(it) / 100.0 },
        satu("224801", 2, Besaran.BATERAI) { u(it) / 500.0 },
        satu("22EE06", 2, Besaran.KESEHATAN) { u(it) / 50.0 },
        // Angka kesehatan yang sama dengan alat bengkel Geely (lebih teliti), menang atas yang di atas bila mobil memilikinya
        satu("22496D", 4, Besaran.KESEHATAN) { u(it, 0, 4) / 100.0 },
        satu("22DD01", 3, Besaran.ODOMETER) { u(it, 0, 3).toDouble() },
        satu("22DD02", 1, Besaran.AKI) { it[0] / 4.0 },
        satu("224907", 3, Besaran.SEL_TINGGI) { u(it, it.size - 2) / 1000.0 },
        satu("224908", 3, Besaran.SEL_RENDAH) { u(it, it.size - 2) / 1000.0 },
        satu("22489C", 4, Besaran.BATAS_ISI) { u(it, 0, 4) / 1_000_000.0 },
        satu("22489E", 4, Besaran.BATAS_PAKAI) { u(it, 0, 4) / 1_000_000.0 },
    ))
    val PENGISI = Ecu("pengisi", arah("1650", "1ECA0E80"), listOf(
        satu("22EE1F", 1, Besaran.SUHU_CHARGER) { suhu(it[0]) },
        satu("22EE07", 1, Besaran.SUHU_DCDC) { suhu(it[0]) },
        satu("22EE04", 1, Besaran.TEGANGAN_DCDC) { it[0] / 10.0 },
        satu("22EE06", 2, Besaran.ARUS_DCDC) { u(it) / 10.0 },
    ))
}

/** Kode OBD-II umum (SAE J1979), berlaku di banyak merek. Mobil sendiri yang memberi tahu mana yang didukung. */
object Umum {
    val SENSOR = listOf(
        satu("010D", 1, Besaran.KECEPATAN) { it[0].toDouble() },
        satu("010C", 2, Besaran.PUTARAN) { u(it) / 4.0 },
        satu("012F", 1, Besaran.BAHAN_BAKAR) { it[0] * 100 / 255.0 },
        satu("015B", 1, Besaran.BATERAI) { it[0] * 100 / 255.0 },
        satu("0142", 2, Besaran.AKI) { u(it) / 1000.0 },
        satu("01A6", 4, Besaran.ODOMETER) { u(it, 0, 4) / 10.0 },
        satu("0146", 1, Besaran.SUHU_LUAR) { suhu(it[0]) },
        satu("0105", 1, Besaran.SUHU_PENDINGIN) { suhu(it[0]) },
    )
    val DI_GEELY = listOf("ATAR", "ATCP18", "ATSP7", "ATSHDB33F1")
}

/**
 * Sedang diisi? Tidak ada kode status colokan yang terbukti untuk EX5, jadi disimpulkan: listrik terus masuk ke baterai
 * selama mobil diam. Mengerem juga memasukkan listrik, maka harus bertahan [TAHAN_MS] dan mobil harus diketahui diam.
 */
class PengenalIsi(private val jam: () -> Long) {
    @Volatile private var sejak = -1L

    fun catat(dayaKw: Double) { if (dayaKw > -MASUK_KW) sejak = -1L else if (sejak < 0) sejak = jam() }
    fun lupakan() { sejak = -1L }

    /** null = tidak bisa dipastikan, termasuk bila kecepatan tidak diketahui. */
    fun mengisi(dayaKw: Double?, kmh: Double?): Boolean? = when {
        dayaKw == null || kmh == null -> null
        kmh >= 1 || sejak < 0 -> false
        else -> jam() - sejak >= TAHAN_MS
    }

    companion object { const val MASUK_KW = 0.5; const val TAHAN_MS = 10_000L }
}

/** Nilai yang tidak masuk akal (mobil lain, kode berubah, data kosong) tidak ditampilkan. */
fun wajar(b: Besaran, v: Double): Boolean = when (b) {
    Besaran.BATERAI, Besaran.BAHAN_BAKAR -> v in 0.0..100.5
    Besaran.KESEHATAN -> v in 20.0..110.0
    Besaran.DAYA -> v in -500.0..500.0
    Besaran.TEGANGAN -> v in 100.0..1000.0
    Besaran.ARUS -> v in -1000.0..1000.0
    Besaran.AKI, Besaran.TEGANGAN_DCDC -> v in 5.0..17.0
    Besaran.ARUS_DCDC -> v in 0.0..400.0
    Besaran.ODOMETER -> v in 0.0..2_000_000.0
    Besaran.KECEPATAN -> v in 0.0..250.0
    Besaran.PUTARAN -> v in 0.0..15_000.0
    Besaran.SEL_TINGGI, Besaran.SEL_RENDAH -> v in 1.5..5.0
    Besaran.SEL_SELISIH -> v in 0.0..2000.0
    Besaran.BATAS_ISI, Besaran.BATAS_PAKAI -> v in 0.0..1000.0
    Besaran.SUHU_LUAR, Besaran.SUHU_PENDINGIN, Besaran.SUHU_CHARGER, Besaran.SUHU_DCDC -> v in -40.0..200.0
}

/** Percakapan dengan alat OBD jenis ELM327. Hanya perintah baca yang bisa lewat, lihat [hanyaBaca]. */
class Elm(masuk: InputStream, private val keluar: OutputStream, private val tutup: () -> Unit) : Closeable {
    private val antrean = LinkedBlockingQueue<Int>()
    private var diam = 0
    /** Jawaban mentah terakhir per perintah, untuk laporan diagnosa. */
    val catatan = java.util.Collections.synchronizedMap(LinkedHashMap<String, String>())

    init {
        Thread({
            try {
                val b = ByteArray(512)
                while (true) { val n = masuk.read(b); if (n < 0) break; for (i in 0 until n) antrean.put(b[i].toInt() and 0xFF) }
            } catch (_: IOException) {}
            antrean.put(PUTUS)
        }, "obd-baca").apply { isDaemon = true }.start()
    }

    /** Baris jawaban, kosong bila alat diam. IOException bila sambungan putus. */
    fun kirim(perintah: String, batasMs: Long = 4000): List<String> {
        require(hanyaBaca(perintah)) { "Perintah OBD ditolak: $perintah" }
        // Sisa jawaban yang terlambat dibuang supaya tidak terbaca sebagai jawaban perintah ini
        while (true) { if ((antrean.poll() ?: break) == PUTUS) throw IOException("OBD terputus") }
        keluar.write((perintah + "\r").toByteArray(Charsets.US_ASCII)); keluar.flush()
        val sb = StringBuilder()
        val akhir = System.nanoTime() + batasMs * 1_000_000
        var selesai = false
        while (!selesai) {
            val sisa = akhir - System.nanoTime()
            val c = (if (sisa > 0) antrean.poll(sisa, TimeUnit.NANOSECONDS) else null) ?: break
            when (c) { PUTUS -> throw IOException("OBD terputus"); '>'.code -> selesai = true; 0 -> {}; else -> sb.append(c.toChar()) }
        }
        if (selesai) diam = 0 else if (++diam >= 3) throw IOException("alat OBD tidak menjawab")
        val baris = sb.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() && !it.replace(" ", "").equals(perintah, true) }
        return baris
    }

    /** Tegangan di colokan OBD menurut alatnya sendiri; tidak bertanya ke komputer mobil. */
    fun teganganColokan(): Double? = kirim("ATRV").firstNotNullOfOrNull { Regex("""(\d+(\.\d+)?)\s*V""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toDoubleOrNull() }

    override fun close() = tutup()

    companion object {
        private const val PUTUS = -1
        private val AT = Regex("AT(Z|E0|H1|S0|M0|L0|AT1|AR|RV|DPN|SP[0-9A]|CP[01][0-9A-F]|SH([0-9A-F]{3}|[0-9A-F]{6})|CRA[0-9A-F]{8})")
        private val BACA = Regex("01[0-9A-F]{2}|22[0-9A-F]{4}")
        /**
         * Batas keselamatan: selain pengaturan alatnya sendiri, yang boleh dikirim ke mobil hanya layanan baca 01 (data
         * langsung) dan 22 (baca data). Menulis, menggerakkan komponen, menghapus kode, dan membuka kunci ditolak di sini.
         */
        fun hanyaBaca(p: String) = AT.matches(p) || BACA.matches(p)

        /**
         * Isi jawaban untuk [perintah] dari baris dengan header (ATH1). Hanya satu bingkai CAN: semua kode yang dipakai
         * muat di situ. Panjang kepala 8 angka (CAN 29 bit) atau 3 (11 bit).
         */
        fun isi(baris: List<String>, perintah: String): List<IntArray> {
            val kode = "%02X".format(perintah.take(2).toInt(16) + 0x40) + perintah.drop(2)
            return baris.mapNotNull { b ->
                val h = b.replace(" ", "").uppercase()
                if (!h.all { it in '0'..'9' || it in 'A'..'F' }) return@mapNotNull null
                for (kepala in intArrayOf(8, 3)) {
                    if (h.length < kepala + 2 + kode.length || h[kepala] != '0') continue
                    val n = h[kepala + 1].digitToInt(16)
                    val data = h.substring(kepala + 2)
                    if (n !in 1..7 || data.length < n * 2 || !data.startsWith(kode)) continue
                    return@mapNotNull data.substring(kode.length, n * 2).chunked(2).map { it.toInt(16) }.toIntArray()
                }
                null
            }
        }

        /** Mobil menjawab bahwa kode ini tidak ada (bukan sekadar sibuk atau tidur). */
        fun ditolak(baris: List<String>, perintah: String) =
            baris.any { Regex("7F" + perintah.take(2) + "(11|12|31)").containsMatchIn(it.replace(" ", "").uppercase()) }
    }
}

/** Mengenali mobil lalu membaca datanya sedikit demi sedikit. Dipakai dari satu utas. */
class PembacaObd(private val elm: Elm, private val jam: () -> Long, private val terima: (Besaran, Double) -> Unit) {
    enum class Mobil(val label: String) { GEELY("Geely EX5"), UMUM("OBD-II umum") }

    var mobil: Mobil? = null; private set
    private var umum: List<Sensor> = emptyList()
    private var umumSiap: List<String> = emptyList()
    private val tidakAda = HashSet<String>()
    private var ecuKini: String? = null
    private var lambatPada = HashMap<String, Long>()
    private var arus: Double? = null
    private val sel = HashMap<Besaran, Double>()

    fun siapkanAlat() {
        elm.kirim("ATZ", 7000)
        for (p in listOf("ATE0", "ATL0", "ATH1", "ATS0", "ATM0", "ATAT1")) elm.kirim(p)
    }

    /** false = tidak ada komputer mobil yang menjawab (mobil mati atau tidur). */
    fun kenali(): Boolean {
        tidakAda.clear(); ecuKini = null; lambatPada.clear()
        arahkan(GeelyEx5.BATERAI.nama, GeelyEx5.BATERAI.siapkan)
        if (GeelyEx5.BATERAI.sensor.filter { it.perintah in setOf("224801", "224803", "22DD01") }.any { baca("baterai", it) == true }) {
            mobil = Mobil.GEELY
            umumSiap = Umum.DI_GEELY
            arahkan("umum", umumSiap)
            val sudah = (GeelyEx5.BATERAI.sensor + GeelyEx5.PENGISI.sensor).flatMap { it.isi }.toSet()
            umum = didukung().filter { s -> s.isi.none { it in sudah } }
            return true
        }
        umumSiap = emptyList()
        // Kembali ke setelan awal supaya arah dan saringan Geely tidak terbawa, lalu alat mencari protokol sendiri
        siapkanAlat(); elm.kirim("ATSP0"); ecuKini = "umum"
        umum = didukung(12_000)
        mobil = if (umum.isNotEmpty()) Mobil.UMUM else null
        return mobil != null
    }

    private fun didukung(batas: Long = 4000): List<Sensor> {
        val ada = HashSet<Int>()
        var dasar = 0
        while (dasar <= 0xA0) {
            val p = "01%02X".format(dasar)
            val j = tanya("umum", p, if (dasar == 0) batas else 4000).let { Elm.isi(it, p) }.filter { it.size >= 4 }
            j.forEach { b -> for (i in 0 until 32) if (b[i / 8] shr (7 - i % 8) and 1 == 1) ada += dasar + i + 1 }
            if (dasar + 0x20 !in ada) break
            dasar += 0x20
        }
        return Umum.SENSOR.filter { it.perintah.drop(2).toInt(16) in ada }
    }

    /** Satu putaran baca. false = tidak satu pun dijawab. */
    fun putaran(): Boolean {
        var ada = false
        val kelompok = if (mobil == Mobil.GEELY)
            listOf(Ecu("umum", umumSiap, umum), GeelyEx5.PENGISI, GeelyEx5.BATERAI) else listOf(Ecu("umum", umumSiap, umum))
        for (e in kelompok) {
            // Di Geely hanya baterai yang ditanya terus; berpindah komputer mobil butuh banyak perintah
            val terus = e.nama == "baterai" || mobil == Mobil.UMUM
            val giliran = e.sensor.filter { s ->
                e.nama + s.perintah !in tidakAda && ((terus && s.cepat) || jam() - (lambatPada[e.nama + s.perintah] ?: -LAMBAT_MS) >= LAMBAT_MS)
            }
            if (giliran.isEmpty()) continue
            arahkan(e.nama, e.siapkan)
            for (s in giliran) {
                lambatPada[e.nama + s.perintah] = jam()
                val r = baca(e.nama, s)
                if (r != null) ada = true
                if (r == false) tidakAda += e.nama + s.perintah
            }
        }
        return ada
    }

    enum class AkhirCari { SELESAI, JALAN, LAJU_TIDAK_DIKETAHUI, TERGANGGU }

    /**
     * Mencoba [DaftarBodi] satu per satu, sekali. [diam]: true = mobil pasti berhenti, false = jalan, null = tidak tahu.
     * Ditanya lagi sebelum setiap kode, dan pencarian berhenti begitu mobil tidak pasti berhenti atau jalur mobil terganggu.
     */
    fun cariBodi(diam: () -> Boolean?, hasil: (HasilBodi) -> Unit): AkhirCari {
        val laju = umum.find { it.isi == listOf(Besaran.KECEPATAN) }
        for ((alamat, daftar) in DaftarBodi.KOMPUTER) {
            if (laju != null) { arahkan("umum", umumSiap); baca("umum", laju) }
            var terjawab = false
            for (a in alamat) {
                for (k in daftar) {
                    when (diam()) { false -> return AkhirCari.JALAN; null -> return AkhirCari.LAJU_TIDAK_DIKETAHUI; else -> {} }
                    arahkan("bodi $a", DaftarBodi.arah(a))
                    val p = "22" + k.kode
                    val baris = tanya("bodi $a", p)
                    if (baris.any { b -> GANGGUAN.any { it in b.uppercase() } }) return AkhirCari.TERGANGGU
                    val ada = baris.any { b -> b.replace(" ", "").let { h -> h.length > 8 && h.all { it.isDigit() || it in 'A'..'F' } } }
                    if (ada) terjawab = true else if (!terjawab) break // komputer ini tidak ada: sisanya tidak perlu ditanyakan
                    val b = Elm.isi(baris, p).firstOrNull()
                    hasil(HasilBodi(k.label, a, k.kode, b?.let { DaftarBodi.hex(it) } ?: "", b?.let { k.arti(it) }))
                }
                if (terjawab) break
            }
            if (!terjawab) daftar.forEach { hasil(HasilBodi(it.label, alamat.last(), it.kode, "", null)) }
        }
        return AkhirCari.SELESAI
    }

    private fun arahkan(nama: String, perintah: List<String>) {
        if (ecuKini == nama) return
        perintah.forEach { elm.kirim(it) }
        ecuKini = nama
    }

    private fun tanya(ecu: String, p: String, batas: Long = 4000): List<String> =
        elm.kirim(p, batas).also { elm.catatan["$ecu $p"] = it.joinToString(" | ").ifEmpty { "(diam)" } }

    /** true = terbaca, false = mobil menjawab kode ini tidak ada, null = tidak dijawab. */
    private fun baca(ecu: String, s: Sensor): Boolean? {
        val baris = tanya(ecu, s.perintah)
        val b = Elm.isi(baris, s.perintah).firstOrNull { it.size >= s.panjang } ?: return if (Elm.ditolak(baris, s.perintah)) false else null
        s.isi.zip(s.arti(b)).forEach { (besaran, v) -> if (v != null && wajar(besaran, v)) catat(besaran, v) }
        return true
    }

    private fun catat(b: Besaran, v: Double) {
        terima(b, v)
        when (b) {
            Besaran.ARUS -> arus = v
            // Arus dan tegangan ditanyakan berurutan; arus negatif = listrik masuk ke baterai
            Besaran.TEGANGAN -> arus?.let { terima(Besaran.DAYA, it * v / 1000); arus = null }
            Besaran.SEL_TINGGI, Besaran.SEL_RENDAH -> {
                sel[b] = v
                val t = sel[Besaran.SEL_TINGGI]; val r = sel[Besaran.SEL_RENDAH]
                if (t != null && r != null && b == Besaran.SEL_RENDAH && t >= r) terima(Besaran.SEL_SELISIH, (t - r) * 1000)
            }
            else -> {}
        }
    }

    companion object {
        const val LAMBAT_MS = 30_000L
        private val GANGGUAN = listOf("ERROR", "BUS", "FULL", "UNABLE")
    }
}
